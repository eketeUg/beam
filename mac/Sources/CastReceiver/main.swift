import AppKit
import AVFoundation
import Network

// Beam Receiver. Usage: BeamReceiver [--port 47555] [--screen N] [--headless] [--windowed]
// Keys: Cmd+F fullscreen, F fit/fill, Cmd+Q quit.
// --headless: no window and no playback. For automated tests: prints the pairing code and what it received.
var listenPort: UInt16 = 47555  // not 5555: adb uses that
var screenIndex: Int? = nil
let argv = CommandLine.arguments
let headless = argv.contains("--headless") || argv.contains("--update-dry-run")
if let i = argv.firstIndex(of: "--port"), i + 1 < argv.count, let p = UInt16(argv[i + 1]) { listenPort = p }
if let i = argv.firstIndex(of: "--screen"), i + 1 < argv.count { screenIndex = Int(argv[i + 1]) }

func log(_ s: String) { print(s); fflush(stdout) }

let bgColor = NSColor(calibratedRed: 0.043, green: 0.063, blue: 0.125, alpha: 1)
let mutedColor = NSColor(calibratedRed: 0.60, green: 0.65, blue: 0.77, alpha: 1)
let accentColor = NSColor(calibratedRed: 0.31, green: 0.55, blue: 1.0, alpha: 1)

func localIPs() -> String {
    var res: [String] = []
    var ifa: UnsafeMutablePointer<ifaddrs>?
    getifaddrs(&ifa)
    var p = ifa
    while let c = p {
        let f = c.pointee
        if f.ifa_addr.pointee.sa_family == UInt8(AF_INET) {
            var host = [CChar](repeating: 0, count: Int(NI_MAXHOST))
            getnameinfo(f.ifa_addr, socklen_t(f.ifa_addr.pointee.sa_len), &host, socklen_t(host.count), nil, 0, NI_NUMERICHOST)
            let ip = String(cString: host)
            if !ip.hasPrefix("127.") { res.append(ip) }
        }
        p = f.ifa_next
    }
    freeifaddrs(ifa)
    return res.joined(separator: " / ")
}

func label(_ s: String, _ size: CGFloat, _ weight: NSFont.Weight, _ color: NSColor) -> NSTextField {
    let t = NSTextField(labelWithString: s)
    t.font = .systemFont(ofSize: size, weight: weight)
    t.textColor = color
    t.alignment = .center
    return t
}

final class AppDelegate: NSObject, NSApplicationDelegate {
    var window: NSWindow!
    var layer: AVSampleBufferDisplayLayer!
    var feeder: H264Feeder!
    var audio: AudioPlayer!
    var listener: NWListener!
    var waiting: NSView!
    var subtitle: NSTextField!
    var codeLabel: NSTextField!
    var debug: NSTextField!
    let updater = Updater()
    let store = PairingStore()
    var activeConnection: NWConnection?
    var videoCount = 0, audioCount = 0, videoBytes = 0
    var showStats = false
    var lastStats = (video: 0, bytes: 0, at: Date())
    let deviceName = Host.current().localizedName ?? "Mac"

    func applicationDidFinishLaunching(_ n: Notification) {
        // --update-dry-run: check GitHub, download + verify + unpack the update, replace nothing, quit.
        if argv.contains("--update-dry-run") {
            updater.dryRun = true
            updater.onStatus = { s in
                log("UPDATE \(s)")
                if s.hasPrefix("DRYRUN") || s.hasPrefix("Update failed") { NSApp.terminate(nil) }
            }
            log("UPDATE current \(updater.currentVersion ?? "none")")
            updater.check { [weak self] l in log("UPDATE found \(l.version)"); self?.updater.update() }
            DispatchQueue.main.asyncAfter(deadline: .now() + 600) { log("UPDATE timeout"); NSApp.terminate(nil) }
            return
        }
        if headless {
            log("CODE \(store.code)")
            startListening()
            return
        }
        let screens = NSScreen.screens
        for (i, s) in screens.enumerated() {
            print("screen \(i): \(s.localizedName) \(Int(s.frame.width))x\(Int(s.frame.height))")
        }
        let screen = screenIndex.flatMap { $0 < screens.count ? screens[$0] : nil } ?? NSScreen.main ?? screens[0]

        window = NSWindow(contentRect: screen.frame, styleMask: [.titled, .closable, .resizable, .miniaturizable],
                          backing: .buffered, defer: false, screen: screen)
        window.title = "Beam Receiver"
        window.backgroundColor = bgColor
        window.collectionBehavior = [.fullScreenPrimary]
        let view = NSView(frame: window.contentLayoutRect)
        view.wantsLayer = true
        layer = AVSampleBufferDisplayLayer()
        layer.videoGravity = .resizeAspect
        layer.backgroundColor = NSColor.black.cgColor
        layer.frame = view.bounds
        layer.autoresizingMask = [.layerWidthSizable, .layerHeightSizable]
        view.layer!.addSublayer(layer)

        buildWaitingScreen(in: view)
        debug = label("", 14, .regular, mutedColor)
        debug.frame = NSRect(x: 16, y: 12, width: 900, height: 20)
        debug.font = .monospacedSystemFont(ofSize: 13, weight: .regular)
        // S shows live stats: frames per second, video Mbit/s, sound buffer, dropped sound, sound gaps.
        Timer.scheduledTimer(withTimeInterval: 1, repeats: true) { [weak self] _ in self?.updateStats() }
        debug.alignment = .left
        debug.autoresizingMask = [.maxXMargin, .maxYMargin]
        view.addSubview(debug)

        window.contentView = view
        window.setFrame(screen.frame, display: true)
        window.makeKeyAndOrderFront(nil)
        if !argv.contains("--windowed") && !argv.contains("--snapshot") { window.toggleFullScreen(nil) }
        if argv.contains("--snapshot") { window.setContentSize(NSSize(width: 1600, height: 1000)) }
        feeder = H264Feeder(layer: layer)
        audio = AudioPlayer()
        installKeys()
        startListening()
        // --snapshot PATH: save the welcome screen as a PNG and quit (README screenshots).
        if let i = argv.firstIndex(of: "--snapshot"), i + 1 < argv.count {
            let path = argv[i + 1]
            DispatchQueue.main.asyncAfter(deadline: .now() + 2.5) {
                let v = self.window.contentView!
                if let rep = v.bitmapImageRepForCachingDisplay(in: v.bounds) {
                    v.cacheDisplay(in: v.bounds, to: rep)
                    try? rep.representation(using: .png, properties: [:])?.write(to: URL(fileURLWithPath: path))
                    log("SNAPSHOT \(path)")
                }
                NSApp.terminate(nil)
            }
        }
    }

    func buildWaitingScreen(in view: NSView) {
        waiting = NSView(frame: view.bounds)
        waiting.wantsLayer = true
        waiting.layer?.backgroundColor = bgColor.cgColor
        waiting.autoresizingMask = [.width, .height]

        // Logo with expanding "broadcast" rings behind it.
        let logoBox = NSView(frame: NSRect(x: 0, y: 0, width: 320, height: 320))
        logoBox.wantsLayer = true
        logoBox.widthAnchor.constraint(equalToConstant: 320).isActive = true
        logoBox.heightAnchor.constraint(equalToConstant: 320).isActive = true
        let center = CGPoint(x: 160, y: 160)
        for i in 0..<3 {
            let ring = CAShapeLayer()
            ring.bounds = CGRect(x: 0, y: 0, width: 200, height: 200)
            ring.position = center
            ring.path = CGPath(ellipseIn: ring.bounds, transform: nil)
            ring.fillColor = nil
            ring.strokeColor = accentColor.cgColor
            ring.lineWidth = 3
            ring.opacity = 0
            let grow = CABasicAnimation(keyPath: "transform.scale")
            grow.fromValue = 0.75; grow.toValue = 1.6
            let fade = CABasicAnimation(keyPath: "opacity")
            fade.fromValue = 0.7; fade.toValue = 0.0
            let g = CAAnimationGroup()
            g.animations = [grow, fade]
            g.duration = 2.6
            g.repeatCount = .infinity
            g.beginTime = CACurrentMediaTime() + Double(i) * 0.87
            g.timingFunction = CAMediaTimingFunction(name: .easeOut)
            ring.add(g, forKey: "pulse")
            logoBox.layer?.addSublayer(ring)
        }
        let logo = CALayer()
        logo.bounds = CGRect(x: 0, y: 0, width: 140, height: 140)
        logo.position = center
        logo.contents = NSApp.applicationIconImage
        logo.contentsGravity = .resizeAspect
        let breathe = CABasicAnimation(keyPath: "transform.scale")
        breathe.fromValue = 1.0; breathe.toValue = 1.07
        breathe.duration = 1.4
        breathe.autoreverses = true
        breathe.repeatCount = .infinity
        breathe.timingFunction = CAMediaTimingFunction(name: .easeInEaseOut)
        logo.add(breathe, forKey: "breathe")
        logoBox.layer?.addSublayer(logo)

        let title = label("Beam", 72, .bold, .white)
        subtitle = label("Waiting for your phone...", 26, .medium, accentColor)
        let me = label("\(deviceName)  \u{2022}  \(localIPs())", 20, .regular, mutedColor)

        // Pairing code card.
        let codeTitle = label("PAIRING CODE", 13, .semibold, mutedColor)
        codeLabel = NSTextField(labelWithString: store.prettyCode)
        codeLabel.font = .monospacedSystemFont(ofSize: 54, weight: .semibold)
        codeLabel.textColor = .white
        codeLabel.alignment = .center
        let codeHint = label("Type this on your phone the first time. After that it connects by itself.", 15, .regular, mutedColor)
        let card = NSStackView(views: [codeTitle, codeLabel, codeHint])
        card.orientation = .vertical
        card.alignment = .centerX
        card.spacing = 8
        card.edgeInsets = NSEdgeInsets(top: 20, left: 40, bottom: 20, right: 40)
        card.wantsLayer = true
        card.layer?.backgroundColor = NSColor(calibratedRed: 0.086, green: 0.114, blue: 0.2, alpha: 1).cgColor
        card.layer?.cornerRadius = 20

        let hint = label("Cmd+F fullscreen   \u{2022}   F fit / fill   \u{2022}   S stats", 15, .regular, mutedColor)

        let stack = NSStackView(views: [logoBox, title, subtitle, me, card, hint])
        stack.orientation = .vertical
        stack.alignment = .centerX
        stack.spacing = 14
        stack.setCustomSpacing(26, after: me)
        stack.setCustomSpacing(22, after: card)
        stack.translatesAutoresizingMaskIntoConstraints = false
        waiting.addSubview(stack)
        NSLayoutConstraint.activate([
            stack.centerXAnchor.constraint(equalTo: waiting.centerXAnchor),
            stack.centerYAnchor.constraint(equalTo: waiting.centerYAnchor),
        ])
        addUpdateBanner()
        view.addSubview(waiting)
        // Gentle fade-in of the welcome screen at launch.
        waiting.alphaValue = 0
        NSAnimationContext.runAnimationGroup { $0.duration = 0.8; self.waiting.animator().alphaValue = 1 }
    }

    /// Top-right banner on the welcome screen when a newer release exists.
    func addUpdateBanner() {
        let box = NSView()
        box.wantsLayer = true
        box.layer?.backgroundColor = NSColor(calibratedRed: 0.106, green: 0.165, blue: 0.29, alpha: 1).cgColor
        box.layer?.cornerRadius = 16
        box.layer?.borderWidth = 1
        box.layer?.borderColor = accentColor.cgColor
        box.isHidden = true
        box.translatesAutoresizingMaskIntoConstraints = false
        let title = label("", 16, .bold, .white)
        let info = label("", 13, .regular, mutedColor)
        title.alignment = .left; info.alignment = .left
        let btn = NSButton(title: "Update", target: nil, action: nil)
        btn.bezelStyle = .rounded
        btn.keyEquivalent = "u"
        btn.keyEquivalentModifierMask = [.command]
        let texts = NSStackView(views: [title, info]); texts.orientation = .vertical; texts.alignment = .leading; texts.spacing = 2
        let row = NSStackView(views: [texts, btn]); row.spacing = 16
        row.edgeInsets = NSEdgeInsets(top: 12, left: 16, bottom: 12, right: 12)
        row.translatesAutoresizingMaskIntoConstraints = false
        box.addSubview(row)
        waiting.addSubview(box)
        NSLayoutConstraint.activate([
            row.leadingAnchor.constraint(equalTo: box.leadingAnchor), row.trailingAnchor.constraint(equalTo: box.trailingAnchor),
            row.topAnchor.constraint(equalTo: box.topAnchor), row.bottomAnchor.constraint(equalTo: box.bottomAnchor),
            box.topAnchor.constraint(equalTo: waiting.topAnchor, constant: 24),
            box.trailingAnchor.constraint(equalTo: waiting.trailingAnchor, constant: -24),
        ])
        updater.onStatus = { info.stringValue = $0 }
        btn.target = self
        btn.action = #selector(updateNow)
        updater.check { [weak self] l in
            title.stringValue = "Beam \(l.version) is out"
            info.stringValue = "You have \(self?.updater.currentVersion ?? "?"). Click Update (Cmd+U)."
            box.isHidden = false
        }
    }

    @objc func updateNow() { updater.update() }

    func showWaiting(_ show: Bool) {
        guard waiting != nil else { return }
        if show {
            waiting.isHidden = false
            NSAnimationContext.runAnimationGroup { $0.duration = 0.35; self.waiting.animator().alphaValue = 1 }
        } else {
            NSAnimationContext.runAnimationGroup({ $0.duration = 0.4; self.waiting.animator().alphaValue = 0 },
                                                 completionHandler: { self.waiting.isHidden = true })
        }
    }

    func refreshCode() {
        if headless { log("CODE \(store.code)"); return }
        DispatchQueue.main.async { self.codeLabel?.stringValue = self.store.prettyCode }
    }

    func updateStats() {
        let now = Date()
        let secs = max(0.001, now.timeIntervalSince(lastStats.at))
        let fps = Double(videoCount - lastStats.video) / secs
        let mbps = Double(videoBytes - lastStats.bytes) * 8 / secs / 1_000_000
        lastStats = (videoCount, videoBytes, now)
        guard showStats, let a = audio else { debug?.stringValue = ""; return }
        debug.stringValue = String(format: "%.0f fps   %.1f Mbit/s   sound buffer %d ms   sound dropped %d   sound gaps %d",
                                   fps, mbps, a.bufferedMs, a.dropped, a.underruns)
    }

    func installKeys() {
        NSEvent.addLocalMonitorForEvents(matching: .keyDown) { [weak self] e in
            guard let self = self else { return e }
            let key = e.charactersIgnoringModifiers?.lowercased() ?? ""
            if key == "f" && e.modifierFlags.contains(.command) { self.window.toggleFullScreen(nil); return nil }
            if key == "q" && e.modifierFlags.contains(.command) { NSApp.terminate(nil); return nil }
            if key == "f" {
                self.layer.videoGravity = self.layer.videoGravity == .resizeAspect ? .resizeAspectFill : .resizeAspect
                return nil
            }
            if key == "s" {
                self.showStats.toggle()
                self.updateStats()
                return nil
            }
            return e
        }
    }

    func startListening() {
        listener = try! NWListener(using: .tcp, on: NWEndpoint.Port(rawValue: listenPort)!)
        listener.service = NWListener.Service(name: "Beam - \(deviceName)", type: "_beam._tcp")  // Bonjour
        listener.newConnectionHandler = { [weak self] c in self?.accept(c) }
        listener.stateUpdateHandler = { [weak self] state in
            if case .failed(let err) = state {
                let msg = "Can't listen on port \(listenPort): \(err.localizedDescription). Is another Beam Receiver open?"
                log("ERROR \(msg)")
                DispatchQueue.main.async { self?.subtitle?.stringValue = msg }
            }
        }
        listener.start(queue: .main)
    }

    func send(_ c: NWConnection, type: UInt8, _ payload: Data, thenClose: Bool = false) {
        var len = UInt32(payload.count + 1).bigEndian
        var frame = Data(bytes: &len, count: 4)
        frame.append(type)
        frame.append(payload)
        c.send(content: frame, completion: .contentProcessed { _ in if thenClose { c.cancel() } })
    }

    /// Packet: [u32 length][u8 type][payload]. Handshake first (types 0x20-0x24), then
    /// type 0 = H.264 Annex-B, 1 = PCM audio, each AES-GCM sealed.
    func accept(_ c: NWConnection) {
        c.start(queue: .global(qos: .userInteractive))
        let session = ServerSession(store: store)
        var buf = Data()
        var v = 0, a = 0, bad = 0
        var isActive = false

        func finish() {
            DispatchQueue.main.async {
                if self.activeConnection === c {
                    self.activeConnection = nil
                    if headless { log("STATS video=\(v) audio=\(a) refused=\(bad)") }
                    self.subtitle?.stringValue = "Disconnected. Waiting for your phone..."
                    self.showWaiting(true)
                }
            }
        }

        func authenticated(phoneHex: String, newKey: Data?) {
            DispatchQueue.main.async {
                if let k = newKey {
                    self.store.save(k, for: phoneHex)
                    self.store.rotateCode()      // a code works once
                    self.refreshCode()
                    if headless { log("PAIRED") } 
                } else if headless { log("RESUMED") }
            }
        }

        // The first packet after the handshake says what the phone wants:
        // media (the phone casts to this Mac) or a display request (this Mac sends to the phone).
        var display: DisplaySession?
        func activateCast() {
            isActive = true
            DispatchQueue.main.async {
                // Newest phone wins.
                let old = self.activeConnection
                self.activeConnection = c
                old?.cancel()
                self.videoCount = 0; self.audioCount = 0; self.videoBytes = 0
                self.audio?.reset()
                self.showWaiting(false)
            }
        }
        func startDisplay(_ request: Data) {
            guard let key = session.displayKey else { c.cancel(); return }
            do {
                let d = try DisplaySession(conn: c, displayKey: key, request: request, testPattern: headless, log: log)
                display = d
                DispatchQueue.main.async {
                    self.displayStarted(d, c)
                    d.start()
                }
            } catch {
                log("DISPLAY refused: \(error.localizedDescription)")
                c.cancel()
            }
        }

        func readMore() {
            c.receive(minimumIncompleteLength: 1, maximumLength: 1 << 20) { [weak self] data, _, done, err in
                guard let self = self else { return }
                if let d = data { buf.append(d) }
                // Walk through the buffer with an offset and trim it once at the end,
                // instead of copying the rest of the buffer after every packet.
                var off = 0
                defer { if off > 0 && !buf.isEmpty { buf.removeSubrange(buf.startIndex..<(buf.startIndex + min(off, buf.count))) } }
                while buf.count - off >= 4 {
                    let s = buf.startIndex + off
                    let len = (Int(buf[s]) << 24) | (Int(buf[s + 1]) << 16) | (Int(buf[s + 2]) << 8) | Int(buf[s + 3])
                    if len < 1 || len > 8_000_000 { c.cancel(); return }
                    if buf.count - off < 4 + len { break }
                    let type = buf[s + 4]
                    let payload = buf.subdata(in: (s + 5)..<(s + 4 + len))
                    off += 4 + len

                    if !session.ready {
                        switch session.handle(type: type, payload: payload) {
                        case .reply(let t, let p): self.send(c, type: t, p)
                        case .accepted(let mac, let phoneHex, let newKey):
                            self.send(c, type: Proto.tAccept, mac)
                            authenticated(phoneHex: phoneHex, newKey: newKey)
                        case .reject(let reason):
                            if session.codeRotated { self.refreshCode() }
                            if headless { log("REFUSED reason=\(reason)") }
                            self.send(c, type: Proto.tReject, Data([reason]), thenClose: true)
                            return
                        case .drop: c.cancel(); return
                        }
                    } else {
                        guard let plain = session.channel?.open(type: type, payload) else {
                            bad += 1
                            if headless { log("TAMPERED packet refused, closing") }
                            c.cancel(); finish(); return
                        }
                        switch type {
                        case 0, 1:
                            if display != nil { break }          // a display connection never casts
                            if !isActive { activateCast() }
                            if type == 0 { v += 1; self.videoCount += 1; self.videoBytes += plain.count; self.feeder?.feed(plain) }
                            else { a += 1; self.audioCount += 1; self.audio?.feed(plain) }
                        case Proto.tDisplayReq:
                            if display == nil && !isActive { startDisplay(plain) }
                        case Proto.tTouch:
                            display?.touch(plain)
                        case Proto.tKeyframe:
                            display?.requestKeyFrame()
                        default:
                            break
                        }
                    }
                }
                if done || err != nil {
                    if isActive { finish() }
                    display?.stop()
                    return
                }
                readMore()
            }
        }
        readMore()
    }

    // MARK: - phone as display

    var displays: [ObjectIdentifier: (DisplaySession, NWConnection)] = [:]
    var statusItem: NSStatusItem?

    /// Runs on main. Beam's own window steps aside, so the phone shows the desktop, not Beam.
    func displayStarted(_ d: DisplaySession, _ c: NWConnection) {
        let id = ObjectIdentifier(d)
        displays[id] = (d, c)
        d.onEnd = { [weak self] in
            guard let self = self else { return }
            self.displays[id] = nil
            c.cancel()
            self.refreshStatusItem()
            if self.displays.isEmpty && !headless {
                self.window?.makeKeyAndOrderFront(nil)
                NSApp.activate(ignoringOtherApps: true)
            }
        }
        refreshStatusItem()
        if headless { return }
        if window.styleMask.contains(.fullScreen) { window.toggleFullScreen(nil) }
        window.orderOut(nil)
    }

    func refreshStatusItem() {
        if headless { return }
        if displays.isEmpty {
            if let s = statusItem { NSStatusBar.system.removeStatusItem(s) }
            statusItem = nil
            return
        }
        if statusItem == nil { statusItem = NSStatusBar.system.statusItem(withLength: NSStatusItem.variableLength) }
        let extend = displays.values.contains { $0.0.mode == .extend }
        statusItem?.button?.title = extend ? "Beam: phone screen" : "Beam: mirroring to phone"
        let menu = NSMenu()
        menu.addItem(withTitle: extend ? "Your phone is a second screen" : "Your screen is shown on your phone", action: nil, keyEquivalent: "")
        menu.addItem(.separator())
        let stop = NSMenuItem(title: "Stop", action: #selector(stopDisplays), keyEquivalent: "")
        stop.target = self
        menu.addItem(stop)
        statusItem?.menu = menu
    }

    @objc func stopDisplays() {
        for (d, _) in displays.values { d.stop() }
    }

    func applicationShouldTerminateAfterLastWindowClosed(_ s: NSApplication) -> Bool { !headless && displays.isEmpty }
}

let app = NSApplication.shared
let delegate = AppDelegate()
app.delegate = delegate
app.setActivationPolicy(headless ? .prohibited : .regular)
if !headless { app.activate(ignoringOtherApps: true) }
app.run()
