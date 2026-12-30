import AVFoundation

/// Plays raw PCM: 48 kHz, 16-bit, stereo, interleaved (what the phone sends).
final class AudioPlayer {
    private let engine = AVAudioEngine()
    private let node = AVAudioPlayerNode()
    private let fmt = AVAudioFormat(standardFormatWithSampleRate: 48000, channels: 2)!
    private let lock = NSLock()
    private var pending = 0

    init() {
        engine.attach(node)
        engine.connect(node, to: engine.mainMixerNode, format: fmt)
        do { try engine.start(); node.play() } catch { print("audio start failed: \(error)") }
    }

    func feed(_ d: Data) {
        let frames = d.count / 4
        guard frames > 0, let buf = AVAudioPCMBuffer(pcmFormat: fmt, frameCapacity: AVAudioFrameCount(frames)) else { return }
        lock.lock()
        // Stay near live: drop audio if more than ~300 ms is queued.
        if pending > 15 { lock.unlock(); return }
        pending += 1
        lock.unlock()
        buf.frameLength = AVAudioFrameCount(frames)
        let l = buf.floatChannelData![0], r = buf.floatChannelData![1]
        d.withUnsafeBytes { (raw: UnsafeRawBufferPointer) in
            let s = raw.bindMemory(to: Int16.self)
            for i in 0..<frames {
                l[i] = Float(Int16(littleEndian: s[2 * i])) / 32768
                r[i] = Float(Int16(littleEndian: s[2 * i + 1])) / 32768
            }
        }
        node.scheduleBuffer(buf) { [weak self] in
            self?.lock.lock(); self?.pending -= 1; self?.lock.unlock()
        }
    }
}
