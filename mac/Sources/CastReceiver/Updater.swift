import AppKit
import CryptoKit

/// Checks GitHub for a newer Beam release and updates the Mac app in place.
///
/// Update = download Beam-Receiver-mac.zip, check it against the release's SHA256SUMS,
/// unpack it, check it is Beam (same bundle id), then a small helper script waits for this
/// app to quit, swaps the new app in, and opens it.
final class Updater {
    static let repo = "eketeUg/beam"
    static let asset = "Beam-Receiver-mac.zip"

    struct Latest { let version: String; let page: URL; let assets: [String: URL] }

    /// Called on the main thread with a status line while updating.
    var onStatus: ((String) -> Void)?
    private(set) var latest: Latest?
    private var busy = false

    /// The app's version. Tests can pretend to be older with BEAM_PRETEND_VERSION.
    var currentVersion: String? {
        ProcessInfo.processInfo.environment["BEAM_PRETEND_VERSION"]
            ?? Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String
    }

    /// Test run: find the update, download it, check it and unpack it, but replace nothing.
    var dryRun = false

    static func parse(_ v: String) -> [Int]? {
        let s = v.hasPrefix("v") ? String(v.dropFirst()) : v
        let p = s.split(separator: ".").prefix(3).map { Int($0.prefix { $0.isNumber }) }
        guard p.count == 3, !p.contains(where: { $0 == nil }) else { return nil }
        return p.map { $0! }
    }

    static func isNewer(_ a: String, than b: String) -> Bool {
        guard let x = parse(a), let y = parse(b) else { return false }
        return x.lexicographicallyPrecedes(y) == false && x != y
    }

    /// Calls back on the main thread with the release, only if it is newer than this app.
    func check(_ found: @escaping (Latest) -> Void) {
        guard let current = currentVersion,   // headless test binaries have no version: never update
              let url = URL(string: "https://api.github.com/repos/\(Updater.repo)/releases/latest") else { return }
        var req = URLRequest(url: url, timeoutInterval: 10)
        req.setValue("application/vnd.github+json", forHTTPHeaderField: "Accept")
        req.setValue("Beam-updater", forHTTPHeaderField: "User-Agent")
        URLSession.shared.dataTask(with: req) { data, resp, _ in
            guard (resp as? HTTPURLResponse)?.statusCode == 200, let data = data,
                  let obj = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
                  let tag = obj["tag_name"] as? String else { return }
            let version = tag.hasPrefix("v") ? String(tag.dropFirst()) : tag
            guard Updater.isNewer(version, than: current) else { return }
            var assets: [String: URL] = [:]
            let prefix = "https://github.com/\(Updater.repo)/releases/download/"
            for a in (obj["assets"] as? [[String: Any]]) ?? [] {
                if let s = a["browser_download_url"] as? String, s.hasPrefix(prefix), let u = URL(string: s) {
                    assets[u.lastPathComponent] = u      // only files from this repo's releases
                }
            }
            guard assets[Updater.asset] != nil, assets["SHA256SUMS"] != nil else { return }
            let page = URL(string: (obj["html_url"] as? String) ?? "") ?? URL(string: "https://github.com/\(Updater.repo)/releases/latest")!
            let l = Latest(version: version, page: page, assets: assets)
            DispatchQueue.main.async { self.latest = l; found(l) }
        }.resume()
    }

    func update() {
        guard let l = latest, !busy else { return }
        let app = dryRun ? URL(fileURLWithPath: "/tmp/Beam Receiver.app") : Bundle.main.bundleURL
        guard dryRun || app.pathExtension == "app",
              FileManager.default.isWritableFile(atPath: app.deletingLastPathComponent().path) else {
            status("Can't replace the app here. Opening the download page.")
            NSWorkspace.shared.open(l.page)
            return
        }
        busy = true
        status("Downloading Beam \(l.version)...")
        DispatchQueue.global(qos: .userInitiated).async {
            do {
                let dir = FileManager.default.temporaryDirectory.appendingPathComponent("beam-update-\(UUID().uuidString)")
                try FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
                let sums = try String(contentsOf: try self.fetch(l.assets["SHA256SUMS"]!, into: dir), encoding: .utf8)
                let zip = try self.fetch(l.assets[Updater.asset]!, into: dir)
                self.status("Checking the download...")
                guard let expected = Updater.checksum(in: sums, for: Updater.asset) else { throw Fail("SHA256SUMS does not list the app") }
                let actual = SHA256.hash(data: try Data(contentsOf: zip)).map { String(format: "%02x", $0) }.joined()
                guard actual == expected else { throw Fail("checksum mismatch: the download is broken or was changed") }
                let unpacked = dir.appendingPathComponent("unpacked")
                try self.run("/usr/bin/ditto", ["-x", "-k", zip.path, unpacked.path])
                let newApp = unpacked.appendingPathComponent(app.lastPathComponent)
                let expectedID = Bundle.main.bundleIdentifier ?? "app.beam.receiver"
                guard let newID = Bundle(url: newApp)?.bundleIdentifier, newID == expectedID else {
                    throw Fail("the download is not Beam Receiver")
                }
                if self.dryRun {
                    let v = Bundle(url: newApp)?.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? "?"
                    self.status("DRYRUN ok: downloaded, checksum matches, unpacked \(newID) \(v)")
                    try? FileManager.default.removeItem(at: dir)
                    self.busy = false
                    return
                }
                self.status("Installing Beam \(l.version)...")
                try self.swapAndRelaunch(newApp: newApp, oldApp: app)
            } catch {
                self.busy = false
                self.status("Update failed: \(error.localizedDescription)")
            }
        }
    }

    // MARK: - helpers

    struct Fail: LocalizedError { let msg: String; init(_ m: String) { msg = m }; var errorDescription: String? { msg } }

    static func checksum(in sums: String, for name: String) -> String? {
        for line in sums.split(separator: "\n") {
            let parts = line.split(whereSeparator: { $0 == " " || $0 == "\t" })
            if parts.count >= 2, parts.last!.replacingOccurrences(of: "*", with: "") == name { return parts[0].lowercased() }
        }
        return nil
    }

    private func status(_ s: String) { DispatchQueue.main.async { self.onStatus?(s) } }

    /// Downloads with URLSession (no quarantine mark, so Gatekeeper does not block the new copy).
    private func fetch(_ url: URL, into dir: URL) throws -> URL {
        let sem = DispatchSemaphore(value: 0)
        var out: URL?, err: Error?
        let dest = dir.appendingPathComponent(url.lastPathComponent)
        let cfg = URLSessionConfiguration.ephemeral
        cfg.timeoutIntervalForRequest = 60
        cfg.timeoutIntervalForResource = 900
        URLSession(configuration: cfg).downloadTask(with: url) { tmp, resp, e in
            defer { sem.signal() }
            if let e = e { err = e; return }
            guard (resp as? HTTPURLResponse)?.statusCode == 200, let tmp = tmp else { err = Fail("download failed"); return }
            do { try FileManager.default.moveItem(at: tmp, to: dest); out = dest } catch { err = error }
        }.resume()
        sem.wait()
        if let e = err { throw e }
        return out!
    }

    private func run(_ tool: String, _ args: [String]) throws {
        let p = Process()
        p.executableURL = URL(fileURLWithPath: tool)
        p.arguments = args
        try p.run(); p.waitUntilExit()
        if p.terminationStatus != 0 { throw Fail("\(URL(fileURLWithPath: tool).lastPathComponent) failed") }
    }

    /// Writes a helper script, starts it, and quits. The script waits for this process to end,
    /// replaces the app, and opens the new one. Paths are passed as arguments, never pasted into code.
    private func swapAndRelaunch(newApp: URL, oldApp: URL) throws {
        let script = newApp.deletingLastPathComponent().deletingLastPathComponent().appendingPathComponent("swap.sh")
        let body = """
        #!/bin/sh
        PID="$1"; NEW="$2"; OLD="$3"; TMPD="$4"
        [ -d "$NEW" ] && [ -n "$OLD" ] || exit 1
        i=0
        while kill -0 "$PID" 2>/dev/null; do i=$((i+1)); [ $i -gt 100 ] && exit 1; sleep 0.1; done
        rm -rf "$OLD.old"
        mv "$OLD" "$OLD.old" && /usr/bin/ditto "$NEW" "$OLD" && rm -rf "$OLD.old" || { rm -rf "$OLD"; mv "$OLD.old" "$OLD"; }
        /usr/bin/xattr -dr com.apple.quarantine "$OLD" 2>/dev/null
        /usr/bin/open "$OLD"
        case "$TMPD" in */beam-update-*) rm -rf "$TMPD" ;; esac
        """
        try body.write(to: script, atomically: true, encoding: .utf8)
        let p = Process()
        p.executableURL = URL(fileURLWithPath: "/bin/sh")
        p.arguments = [script.path, String(ProcessInfo.processInfo.processIdentifier), newApp.path, oldApp.path,
                       script.deletingLastPathComponent().path]
        try p.run()
        DispatchQueue.main.async { NSApp.terminate(nil) }
    }
}
