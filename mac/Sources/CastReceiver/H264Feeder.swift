import AVFoundation
import CoreMedia

/// Turns Annex-B H.264 packets into CMSampleBuffers and shows them at once.
final class H264Feeder {
    let layer: AVSampleBufferDisplayLayer
    var sps: Data?
    var pps: Data?
    var format: CMVideoFormatDescription?

    init(layer: AVSampleBufferDisplayLayer) { self.layer = layer }

    func splitNALs(_ d: Data) -> [Data] {
        let b = [UInt8](d)
        var starts: [(Int, Int)] = []
        var i = 0
        while i + 3 <= b.count {
            if b[i] == 0, b[i + 1] == 0, b[i + 2] == 1 { starts.append((i, 3)); i += 3 }
            else if i + 4 <= b.count, b[i] == 0, b[i + 1] == 0, b[i + 2] == 0, b[i + 3] == 1 { starts.append((i, 4)); i += 4 }
            else { i += 1 }
        }
        var out: [Data] = []
        for (k, s) in starts.enumerated() {
            let begin = s.0 + s.1
            let end = k + 1 < starts.count ? starts[k + 1].0 : b.count
            if end > begin { out.append(Data(b[begin..<end])) }
        }
        return out
    }

    func makeFormat() {
        guard let s = sps, let p = pps else { return }
        s.withUnsafeBytes { (sb: UnsafeRawBufferPointer) in
            p.withUnsafeBytes { (pb: UnsafeRawBufferPointer) in
                let ptrs: [UnsafePointer<UInt8>] = [
                    sb.bindMemory(to: UInt8.self).baseAddress!,
                    pb.bindMemory(to: UInt8.self).baseAddress!,
                ]
                let sizes = [s.count, p.count]
                CMVideoFormatDescriptionCreateFromH264ParameterSets(
                    allocator: nil, parameterSetCount: 2, parameterSetPointers: ptrs,
                    parameterSetSizes: sizes, nalUnitHeaderLength: 4, formatDescriptionOut: &format)
            }
        }
    }

    func feed(_ packet: Data) {
        var avcc = Data()
        var isKey = false
        for n in splitNALs(packet) {
            switch n[n.startIndex] & 0x1F {
            case 7: if sps != n { sps = n; format = nil }
            case 8: if pps != n { pps = n; format = nil }
            case 1, 5:
                if n[n.startIndex] & 0x1F == 5 { isKey = true }
                var len = UInt32(n.count).bigEndian
                avcc.append(Data(bytes: &len, count: 4))
                avcc.append(n)
            default: break
            }
        }
        if format == nil { makeFormat() }
        guard let fmt = format, !avcc.isEmpty else { return }

        var block: CMBlockBuffer?
        let size = avcc.count
        CMBlockBufferCreateWithMemoryBlock(
            allocator: nil, memoryBlock: nil, blockLength: size, blockAllocator: nil,
            customBlockSource: nil, offsetToData: 0, dataLength: size, flags: 0, blockBufferOut: &block)
        guard let bb = block else { return }
        avcc.withUnsafeBytes {
            _ = CMBlockBufferReplaceDataBytes(with: $0.baseAddress!, blockBuffer: bb, offsetIntoDestination: 0, dataLength: size)
        }
        var timing = CMSampleTimingInfo(
            duration: .invalid,
            presentationTimeStamp: CMClockGetTime(CMClockGetHostTimeClock()),
            decodeTimeStamp: .invalid)
        var sample: CMSampleBuffer?
        var sz = size
        CMSampleBufferCreateReady(
            allocator: nil, dataBuffer: bb, formatDescription: fmt, sampleCount: 1,
            sampleTimingEntryCount: 1, sampleTimingArray: &timing,
            sampleSizeEntryCount: 1, sampleSizeArray: &sz, sampleBufferOut: &sample)
        guard let sb = sample else { return }
        if let att = CMSampleBufferGetSampleAttachmentsArray(sb, createIfNecessary: true) as? [NSMutableDictionary] {
            att.first?[kCMSampleAttachmentKey_DisplayImmediately] = true
            if !isKey { att.first?[kCMSampleAttachmentKey_NotSync] = true }
        }
        DispatchQueue.main.async {
            if self.layer.status == .failed { self.layer.flush() }
            self.layer.enqueue(sb)
        }
    }
}
