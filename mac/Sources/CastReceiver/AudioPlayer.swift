import AVFoundation

/// Plays raw PCM: 48 kHz, 16-bit, stereo, interleaved (what the phone sends), in 20 ms chunks.
///
/// Network packets never arrive at a perfectly even pace. Playing each chunk the moment it
/// arrives leaves tiny gaps, which you hear as crackling. So the player keeps a small cushion:
///   - it waits until `startChunks` are queued before it starts (and after it runs dry),
///   - it drops the oldest sound when more than `maxChunks` wait, so delay never builds up.
final class AudioPlayer {
    static let chunkMs = 20
    private let startChunks = 4      // 80 ms cushion
    private let maxChunks = 10       // never more than 200 ms behind

    private let engine = AVAudioEngine()
    private let node = AVAudioPlayerNode()
    private let fmt = AVAudioFormat(standardFormatWithSampleRate: 48000, channels: 2)!
    private let lock = NSLock()
    private var queued = 0           // chunks scheduled and not yet played
    private var waiting: [AVAudioPCMBuffer] = []   // held back while building the cushion
    private var priming = true
    private(set) var dropped = 0
    private(set) var underruns = 0

    /// Sound waiting to play, in milliseconds.
    var bufferedMs: Int { lock.lock(); defer { lock.unlock() }; return (queued + waiting.count) * AudioPlayer.chunkMs }

    init() {
        engine.attach(node)
        engine.connect(node, to: engine.mainMixerNode, format: fmt)
        do { try engine.start(); node.play() } catch { print("audio start failed: \(error)") }
    }

    func feed(_ d: Data) {
        guard let buf = makeBuffer(d) else { return }
        lock.lock()
        if priming {
            waiting.append(buf)
            if waiting.count >= startChunks {
                priming = false
                let toPlay = waiting
                waiting.removeAll()
                lock.unlock()
                toPlay.forEach(schedule)
                return
            }
            lock.unlock()
            return
        }
        if queued >= maxChunks {
            // Too far behind: skip this chunk instead of adding delay.
            dropped += 1
            lock.unlock()
            return
        }
        lock.unlock()
        schedule(buf)
    }

    private func schedule(_ buf: AVAudioPCMBuffer) {
        lock.lock(); queued += 1; lock.unlock()
        node.scheduleBuffer(buf) { [weak self] in
            guard let self = self else { return }
            self.lock.lock()
            if self.queued > 0 { self.queued -= 1 }   // stop() in reset() can call this late
            if self.queued == 0 && !self.priming {
                // Ran dry: build the cushion again before playing on.
                self.priming = true
                self.underruns += 1
            }
            self.lock.unlock()
        }
    }

    private func makeBuffer(_ d: Data) -> AVAudioPCMBuffer? {
        let frames = d.count / 4
        guard frames > 0, let buf = AVAudioPCMBuffer(pcmFormat: fmt, frameCapacity: AVAudioFrameCount(frames)) else { return nil }
        buf.frameLength = AVAudioFrameCount(frames)
        let l = buf.floatChannelData![0], r = buf.floatChannelData![1]
        d.withUnsafeBytes { (raw: UnsafeRawBufferPointer) in
            let s = raw.bindMemory(to: Int16.self)
            for i in 0..<frames {
                l[i] = Float(Int16(littleEndian: s[2 * i])) / 32768
                r[i] = Float(Int16(littleEndian: s[2 * i + 1])) / 32768
            }
        }
        return buf
    }

    /// Forget queued sound (new connection).
    func reset() {
        lock.lock()
        waiting.removeAll()
        priming = true
        lock.unlock()
        node.stop()
        lock.lock(); queued = 0; lock.unlock()
        node.play()
    }
}
