import AppKit
import CoreMedia
import Network
import ScreenCaptureKit
import VideoToolbox

/// Phone as a Mac display. The phone asked for the Mac's picture:
///   mirror: the main screen, scaled to fit the phone
///   extend: a new virtual screen the size of the phone, where you can drag windows
/// Frames: ScreenCaptureKit -> VideoToolbox H.264 -> Annex-B -> sealed with the display key -> phone.
/// Touches from the phone become mouse clicks and drags on that screen.
final class DisplaySession: NSObject, SCStreamOutput, SCStreamDelegate {
    enum Mode: UInt8 { case mirror = 0, extend = 1 }

    let mode: Mode
    private let conn: NWConnection
    private let seal: SealChannel
    private let phoneW: Int, phoneH: Int
    private let testPattern: Bool
    private let log: (String) -> Void
    var onEnd: (() -> Void)?

    private let queue = DispatchQueue(label: "beam.display", qos: .userInteractive)
    private var virtual: CGVirtualDisplay?
    private(set) var displayID: CGDirectDisplayID = CGMainDisplayID()
    private var stream: SCStream?
    private var encoder: VTCompressionSession?
    private var encW = 0, encH = 0
    private var forceKey = true
    private var lastBuffer: CVPixelBuffer?
    private var lastFrameAt = Date.distantPast
    private var timer: DispatchSourceTimer?
    private var inflight = 0                  // frames handed to the network, not yet sent
    private var stopped = false
    private var mouseDown = false
    private var testTick = 0
    private(set) var frames = 0

    init(conn: NWConnection, displayKey: Data, request: Data, testPattern: Bool, log: @escaping (String) -> Void) throws {
        guard request.count == 9, let m = Mode(rawValue: request[request.startIndex]) else { throw DisplayError("bad request") }
        func u32(_ o: Int) -> Int {
            let s = request.startIndex + o
            return (Int(request[s]) << 24) | (Int(request[s + 1]) << 16) | (Int(request[s + 2]) << 8) | Int(request[s + 3])
        }
        let w = u32(1), h = u32(5)
        guard (320...4096).contains(w), (240...4096).contains(h) else { throw DisplayError("bad size \(w)x\(h)") }
        mode = m
        self.conn = conn
        seal = SealChannel(displayKey)
        phoneW = w & ~1; phoneH = h & ~1
        self.testPattern = testPattern
        self.log = log
        super.init()
    }

    struct DisplayError: LocalizedError { let m: String; init(_ s: String) { m = s }; var errorDescription: String? { m } }

    // MARK: - start / stop

    func start() {
        log("DISPLAY start mode=\(mode == .extend ? "extend" : "mirror") phone=\(phoneW)x\(phoneH)")
        if testPattern { queue.async { self.startTestPattern() }; return }
        if mode == .extend {
            if !makeVirtualDisplay() {
                sendError("Could not add a virtual screen on this Mac. Showing a mirror instead.")
            }
        }
        startCapture(attempt: 0)
        // Re-send the last picture when asked for a full frame while the screen is still.
        let t = DispatchSource.makeTimerSource(queue: queue)
        t.schedule(deadline: .now() + 1, repeating: 0.5)
        t.setEventHandler { [weak self] in
            guard let self = self, !self.stopped, self.forceKey, let pb = self.lastBuffer,
                  Date().timeIntervalSince(self.lastFrameAt) > 0.4 else { return }
            self.encode(pb)
        }
        t.resume()
        timer = t
    }

    func stop() {
        queue.async {
            guard !self.stopped else { return }
            self.stopped = true
            self.timer?.cancel()
            self.stream?.stopCapture { _ in }
            self.stream = nil
            if let e = self.encoder { VTCompressionSessionInvalidate(e) }
            self.encoder = nil
            // Short pause before hanging up, so an error message sent just before reaches the phone.
            DispatchQueue.main.asyncAfter(deadline: .now() + 0.5) {
                self.virtual = nil          // releasing it removes the virtual screen
                self.log("DISPLAY stopped after \(self.frames) frames")
                self.onEnd?()
            }
        }
    }

    // MARK: - virtual screen (extend)

    private func makeVirtualDisplay() -> Bool {
        let desc = CGVirtualDisplayDescriptor()
        desc.setDispatchQueue(DispatchQueue.main)
        desc.name = "Beam Phone"
        desc.maxPixelsWide = UInt32(phoneW)
        desc.maxPixelsHigh = UInt32(phoneH)
        // About a 6.5" phone; macOS uses this for the default text size.
        desc.sizeInMillimeters = CGSize(width: 150, height: 150 * Double(phoneH) / Double(phoneW))
        desc.vendorID = 0xBEA0
        desc.productID = 0x0001
        desc.serialNum = 0x0001
        let display = CGVirtualDisplay(descriptor: desc)
        guard display.displayID != 0 else { return false }
        let settings = CGVirtualDisplaySettings()
        settings.hiDPI = 1                  // sharp text: each point is 2x2 phone pixels
        settings.modes = [
            CGVirtualDisplayMode(width: UInt(phoneW / 2), height: UInt(phoneH / 2), refreshRate: 60),
            CGVirtualDisplayMode(width: UInt(phoneW), height: UInt(phoneH), refreshRate: 60),
        ]
        guard display.apply(settings) else { return false }
        virtual = display
        displayID = display.displayID
        pickHiDPIMode()
        log("DISPLAY virtual screen \(displayID)")
        return true
    }

    /// Choose the mode that fills the phone's pixels at 2x (Retina) if macOS offers it.
    private func pickHiDPIMode() {
        let opts = [kCGDisplayShowDuplicateLowResolutionModes: kCFBooleanTrue] as CFDictionary
        guard let modes = CGDisplayCopyAllDisplayModes(displayID, opts) as? [CGDisplayMode] else { return }
        if let m = modes.first(where: { $0.pixelWidth == phoneW && $0.width == phoneW / 2 }) {
            CGDisplaySetDisplayMode(displayID, m, nil)
        }
    }

    // MARK: - capture

    private func outputSize() -> (Int, Int) {
        // Pixel size of the screen we capture, scaled down to fit the phone. Even numbers for H.264.
        var w = phoneW, h = phoneH
        if let m = CGDisplayCopyDisplayMode(displayID) {
            let sw = Double(m.pixelWidth), sh = Double(m.pixelHeight)
            let s = min(Double(phoneW) / sw, Double(phoneH) / sh, 1)
            w = Int(sw * s) & ~1; h = Int(sh * s) & ~1
        }
        return (max(w, 320), max(h, 240))
    }

    private func startCapture(attempt: Int) {
        SCShareableContent.getExcludingDesktopWindows(false, onScreenWindowsOnly: true) { [weak self] content, err in
            guard let self = self, !self.stopped else { return }
            if let err = err {
                self.sendError("Beam Receiver needs Screen Recording permission. On the Mac: System Settings, Privacy & Security, Screen & System Audio Recording, turn on Beam Receiver, then try again. (\(err.localizedDescription))")
                self.stop(); return
            }
            guard let display = content?.displays.first(where: { $0.displayID == self.displayID }) else {
                // A new virtual screen takes a moment to show up.
                if attempt < 20 {
                    self.queue.asyncAfter(deadline: .now() + 0.25) { self.startCapture(attempt: attempt + 1) }
                } else {
                    self.sendError("The Mac screen did not show up for capture."); self.stop()
                }
                return
            }
            let (w, h) = self.outputSize()
            let cfg = SCStreamConfiguration()
            cfg.width = w
            cfg.height = h
            cfg.minimumFrameInterval = CMTime(value: 1, timescale: 60)
            cfg.pixelFormat = kCVPixelFormatType_420YpCbCr8BiPlanarVideoRange
            cfg.showsCursor = true
            cfg.queueDepth = 5
            let filter = SCContentFilter(display: display, excludingWindows: [])
            let s = SCStream(filter: filter, configuration: cfg, delegate: self)
            do {
                try s.addStreamOutput(self, type: .screen, sampleHandlerQueue: self.queue)
            } catch {
                self.sendError("Capture failed: \(error.localizedDescription)"); self.stop(); return
            }
            self.stream = s
            s.startCapture { e in
                if let e = e { self.sendError("Capture failed: \(e.localizedDescription)"); self.stop() }
                else { self.log("DISPLAY capturing \(w)x\(h) from screen \(self.displayID)") }
            }
        }
    }

    func stream(_ stream: SCStream, didOutputSampleBuffer sb: CMSampleBuffer, of type: SCStreamOutputType) {
        guard type == .screen, !stopped,
              let atts = CMSampleBufferGetSampleAttachmentsArray(sb, createIfNecessary: false) as? [[SCStreamFrameInfo: Any]],
              let raw = atts.first?[.status] as? Int, SCFrameStatus(rawValue: raw) == .complete,
              let pb = CMSampleBufferGetImageBuffer(sb) else { return }
        lastBuffer = pb
        encode(pb)
    }

    func stream(_ stream: SCStream, didStopWithError error: Error) {
        sendError("Capture stopped: \(error.localizedDescription)")
        stop()
    }

    // MARK: - test pattern (headless tests: no screen, no permission needed)

    private func startTestPattern() {
        let w = min(phoneW, 1280) & ~1, h = min(phoneH, 720) & ~1
        let attrs = [kCVPixelBufferIOSurfacePropertiesKey: [:]] as CFDictionary
        let t = DispatchSource.makeTimerSource(queue: queue)
        t.schedule(deadline: .now(), repeating: 1.0 / 30)
        t.setEventHandler { [weak self] in
            guard let self = self, !self.stopped else { return }
            var pb: CVPixelBuffer?
            CVPixelBufferCreate(nil, w, h, kCVPixelFormatType_420YpCbCr8BiPlanarVideoRange, attrs, &pb)
            guard let p = pb else { return }
            CVPixelBufferLockBaseAddress(p, [])
            let y = CVPixelBufferGetBaseAddressOfPlane(p, 0)!.assumingMemoryBound(to: UInt8.self)
            let ys = CVPixelBufferGetBytesPerRowOfPlane(p, 0)
            for row in 0..<h { for col in 0..<w { y[row * ys + col] = UInt8((col + row + self.testTick * 8) & 0xFF) } }
            let uv = CVPixelBufferGetBaseAddressOfPlane(p, 1)!.assumingMemoryBound(to: UInt8.self)
            memset(uv, 128, CVPixelBufferGetBytesPerRowOfPlane(p, 1) * h / 2)
            CVPixelBufferUnlockBaseAddress(p, [])
            self.testTick += 1
            self.encode(p)
        }
        t.resume()
        timer = t
    }

    // MARK: - encode (always on `queue`)

    private func makeEncoder(_ w: Int, _ h: Int) -> Bool {
        if let e = encoder { VTCompressionSessionInvalidate(e); encoder = nil }
        var s: VTCompressionSession?
        let spec = [kVTVideoEncoderSpecification_EnableLowLatencyRateControl: kCFBooleanTrue] as CFDictionary
        var st = VTCompressionSessionCreate(allocator: nil, width: Int32(w), height: Int32(h), codecType: kCMVideoCodecType_H264,
                                            encoderSpecification: spec, imageBufferAttributes: nil, compressedDataAllocator: nil,
                                            outputCallback: nil, refcon: nil, compressionSessionOut: &s)
        if st != noErr {   // older Macs: no low-latency mode
            st = VTCompressionSessionCreate(allocator: nil, width: Int32(w), height: Int32(h), codecType: kCMVideoCodecType_H264,
                                            encoderSpecification: nil, imageBufferAttributes: nil, compressedDataAllocator: nil,
                                            outputCallback: nil, refcon: nil, compressionSessionOut: &s)
        }
        guard st == noErr, let e = s else { return false }
        VTSessionSetProperty(e, key: kVTCompressionPropertyKey_RealTime, value: kCFBooleanTrue)
        VTSessionSetProperty(e, key: kVTCompressionPropertyKey_ProfileLevel, value: kVTProfileLevel_H264_Main_AutoLevel)
        VTSessionSetProperty(e, key: kVTCompressionPropertyKey_AllowFrameReordering, value: kCFBooleanFalse)   // no B-frames: less delay
        VTSessionSetProperty(e, key: kVTCompressionPropertyKey_AverageBitRate, value: NSNumber(value: 10_000_000))
        VTSessionSetProperty(e, key: kVTCompressionPropertyKey_ExpectedFrameRate, value: NSNumber(value: 60))
        VTSessionSetProperty(e, key: kVTCompressionPropertyKey_MaxKeyFrameInterval, value: NSNumber(value: 240))
        VTCompressionSessionPrepareToEncodeFrames(e)
        encoder = e; encW = w; encH = h
        forceKey = true
        return true
    }

    private func encode(_ pb: CVPixelBuffer) {
        let w = CVPixelBufferGetWidth(pb), h = CVPixelBufferGetHeight(pb)
        if encoder == nil || w != encW || h != encH { guard makeEncoder(w, h) else { return } }
        guard let e = encoder else { return }
        lastFrameAt = Date()
        let key = forceKey
        forceKey = false
        let props = key ? [kVTEncodeFrameOptionKey_ForceKeyFrame: kCFBooleanTrue] as CFDictionary : nil
        let pts = CMClockGetTime(CMClockGetHostTimeClock())
        VTCompressionSessionEncodeFrame(e, imageBuffer: pb, presentationTimeStamp: pts, duration: .invalid,
                                        frameProperties: props, infoFlagsOut: nil) { [weak self] status, _, sb in
            guard status == noErr, let sb = sb, let self = self else { return }
            self.queue.async { self.send(sb) }
        }
    }

    /// AVCC sample -> Annex-B bytes (SPS and PPS in front of key frames), then out to the phone.
    private func send(_ sb: CMSampleBuffer) {
        guard !stopped, let bb = CMSampleBufferGetDataBuffer(sb) else { return }
        var isKey = true
        if let atts = CMSampleBufferGetSampleAttachmentsArray(sb, createIfNecessary: false) as? [[CFString: Any]],
           let notSync = atts.first?[kCMSampleAttachmentKey_NotSync] as? Bool, notSync { isKey = false }
        // Network behind: skip frames up to the next key frame instead of falling behind.
        if inflight >= 4 && !isKey { forceKey = true; return }
        let start: [UInt8] = [0, 0, 0, 1]
        var out = Data()
        if isKey, let fmt = CMSampleBufferGetFormatDescription(sb) {
            var count = 0
            CMVideoFormatDescriptionGetH264ParameterSetAtIndex(fmt, parameterSetIndex: 0, parameterSetPointerOut: nil,
                                                               parameterSetSizeOut: nil, parameterSetCountOut: &count, nalUnitHeaderLengthOut: nil)
            for i in 0..<count {
                var p: UnsafePointer<UInt8>?; var n = 0
                CMVideoFormatDescriptionGetH264ParameterSetAtIndex(fmt, parameterSetIndex: i, parameterSetPointerOut: &p,
                                                                   parameterSetSizeOut: &n, parameterSetCountOut: nil, nalUnitHeaderLengthOut: nil)
                if let p = p { out.append(contentsOf: start); out.append(p, count: n) }
            }
        }
        let total = CMBlockBufferGetDataLength(bb)
        var avcc = Data(count: total)
        let ok = avcc.withUnsafeMutableBytes { CMBlockBufferCopyDataBytes(bb, atOffset: 0, dataLength: total, destination: $0.baseAddress!) } == noErr
        guard ok else { return }
        var i = 0
        while i + 4 <= total {
            let len = (Int(avcc[i]) << 24) | (Int(avcc[i + 1]) << 16) | (Int(avcc[i + 2]) << 8) | Int(avcc[i + 3])
            i += 4
            guard len > 0, i + len <= total else { break }
            out.append(contentsOf: start)
            out.append(avcc.subdata(in: i..<(i + len)))
            i += len
        }
        frames += 1
        write(type: 0, out)
    }

    private func write(type: UInt8, _ plain: Data) {
        guard let sealed = seal.seal(type: type, plain) else { return }
        var len = UInt32(sealed.count + 1).bigEndian
        var frame = Data(bytes: &len, count: 4)
        frame.append(type)
        frame.append(sealed)
        inflight += 1
        conn.send(content: frame, completion: .contentProcessed { [weak self] err in
            guard let self = self else { return }
            self.queue.async {
                self.inflight -= 1
                if err != nil { self.stop() }
            }
        })
    }

    func sendError(_ msg: String) {
        log("DISPLAY error: \(msg)")
        queue.async { self.write(type: 0x34, Data(msg.utf8)) }
    }

    // MARK: - from the phone

    func requestKeyFrame() {
        queue.async { self.forceKey = true }
        log("KEYREQ")
    }

    /// action: 0 down, 1 move, 2 up. x, y: 0...1 of the picture.
    func touch(_ p: Data) {
        guard p.count == 9 else { return }
        let a = p[p.startIndex]
        func f32(_ o: Int) -> Float {
            let s = p.startIndex + o
            let bits = (UInt32(p[s]) << 24) | (UInt32(p[s + 1]) << 16) | (UInt32(p[s + 2]) << 8) | UInt32(p[s + 3])
            return max(0, min(1, Float(bitPattern: bits)))
        }
        let x = f32(1), y = f32(5)
        if testPattern { log(String(format: "TOUCH %d %.2f %.2f", a, x, y)); return }
        DispatchQueue.main.async { self.postMouse(action: a, x: CGFloat(x), y: CGFloat(y)) }
    }

    private var askedAccessibility = false

    private func postMouse(action: UInt8, x: CGFloat, y: CGFloat) {
        guard AXIsProcessTrusted() else {
            if !askedAccessibility {
                askedAccessibility = true
                let opts = [kAXTrustedCheckOptionPrompt.takeUnretainedValue(): true] as CFDictionary
                _ = AXIsProcessTrustedWithOptions(opts)
                sendError("To use touch, allow Beam Receiver in System Settings, Privacy & Security, Accessibility.")
            }
            return
        }
        let b = CGDisplayBounds(displayID)
        let pt = CGPoint(x: b.minX + x * b.width, y: b.minY + y * b.height)
        let type: CGEventType
        switch action {
        case 0: type = .leftMouseDown; mouseDown = true
        case 2: type = .leftMouseUp; mouseDown = false
        default: type = mouseDown ? .leftMouseDragged : .mouseMoved
        }
        CGEvent(mouseEventSource: nil, mouseType: type, mouseCursorPosition: pt, mouseButton: .left)?.post(tap: .cghidEventTap)
    }
}
