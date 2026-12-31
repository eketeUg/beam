<p align="center">
  <img src="docs/icon.png" width="140" alt="Beam logo">
</p>

<h1 align="center">Beam</h1>

<p align="center">
  Cast your Android screen, with sound, to a Mac, a monitor or a TV.<br>
  No cloud. No account. No ads. Your video never leaves your Wi-Fi.
</p>

<p align="center">
  <a href="https://github.com/eketeUg/beam/releases/latest"><b>Download the latest release</b></a>
  &nbsp;&middot;&nbsp;
  <a href="https://github.com/eketeUg/beam/actions/workflows/build.yml"><img src="https://github.com/eketeUg/beam/actions/workflows/build.yml/badge.svg" alt="Build status"></a>
</p>

<p align="center">
  <img src="docs/shots/phone-home.png" width="230" alt="Beam on the phone: screens nearby">
  &nbsp;
  <img src="docs/shots/phone-pair.png" width="230" alt="Typing the pairing code">
  &nbsp;
  <img src="docs/shots/phone-casting.png" width="230" alt="Casting, with pause, mute and stop">
</p>

<p align="center">
  <img src="docs/video/beam-demo.gif" width="720" alt="Beam demo: open Beam on a Mac or TV, the phone finds it, pair once with the code, watch with sound"><br>
  <a href="https://github.com/eketeUg/beam/raw/main/docs/video/beam-demo.mp4">Download the video with sound (MP4, 16:9)</a> &nbsp;&middot;&nbsp; <a href="https://github.com/eketeUg/beam/raw/main/docs/video/beam-demo-vertical.mp4">Vertical version (9:16)</a>
</p>

---

## Table of contents

1. [What Beam does](#what-beam-does)
2. [Screenshots](#screenshots)
3. [Downloads](#downloads)
4. [Quick start](#quick-start)
5. [Pairing](#pairing)
6. [The three apps](#the-three-apps)
7. [Ways to connect](#ways-to-connect)
8. [Use it on a monitor or TV](#use-it-on-a-monitor-or-tv)
9. [Controls](#controls)
10. [Requirements](#requirements)
11. [Install](#install) and [Updates](#updates)
12. [Troubleshooting](#troubleshooting)
13. [Limits you should know](#limits-you-should-know)
14. [Privacy and security](#privacy-and-security)
15. [How it works](#how-it-works)
16. [The wire protocol](#the-wire-protocol)
17. [Project layout](#project-layout)
18. [Build from source](#build-from-source)
19. [Tests and CI](#tests-and-ci)
20. [Roadmap](#roadmap)
21. [Contributing](#contributing)
22. [License](#license)

---

## What Beam does

Beam sends what is on your Android phone to a bigger screen, live, with sound.

You can watch a video from your phone fullscreen on your MacBook, on an external monitor plugged into the MacBook, or on any TV or monitor that has an Android TV stick or box on its HDMI port.

- **Video:** your whole phone screen, up to 1920 pixels on the long side, 60 frames per second, H.264 at 8 Mbit/s.
- **Stays live:** when Wi-Fi slows down, Beam skips old frames instead of falling behind.
- **Sound:** the phone's media sound, 48 kHz stereo.
- **Encrypted and paired:** every stream is encrypted with AES-256-GCM. A phone must type a pairing code once before a screen accepts it.
- **Rotation:** turn the phone and the picture turns with it.
- **Finds screens by itself:** open Beam on a Mac or TV and the phone lists it. No typing IP addresses.
- **Two ways to connect:** Wi-Fi, or a USB cable (lowest delay, no Wi-Fi needed).
- **Pause and mute** from the phone.
- **Phone as a Mac screen:** turn the phone into a second screen for your Mac, or mirror the Mac on it. Touch to click and drag. See [Phone as a Mac screen](#phone-as-a-mac-screen).
- **Second-screen mode:** on phones that support video out over USB-C, play a video file on a TV with a cable, and use the phone as the remote.

## Screenshots

**Mac receiver**, waiting for a phone. The pairing code is on screen.

<img src="docs/shots/mac-welcome.png" width="720" alt="Beam Receiver on a Mac">

**Beam TV** on an Android TV, stick or box.

<img src="docs/shots/tv-welcome.png" width="720" alt="Beam TV welcome screen">

| Screens nearby | Pairing code | Casting |
|---|---|---|
| <img src="docs/shots/phone-home.png" width="240" alt="Screens nearby"> | <img src="docs/shots/phone-pair.png" width="240" alt="Pairing code"> | <img src="docs/shots/phone-casting.png" width="240" alt="Casting"> |

The phone and TV screenshots come from the Android emulator. The Mac one is the real app.

## Downloads

Get the files from the [Releases page](https://github.com/eketeUg/beam/releases/latest).

| File | For | What it is |
|---|---|---|
| `Beam-phone.apk` | Your Android phone | The sender. Shows the screen list and the casting controls. |
| `Beam-TV.apk` | Android TV, Google TV, Fire TV stick, any Android box | The receiver for a TV or monitor. |
| `Beam.dmg` | MacBook, iMac, Mac mini | The receiver for a Mac and its monitors, as a drag-to-install disk image. Apple silicon and Intel. |
| `Beam-Receiver-mac.zip` | Mac | The same Mac app as a zip. `install.sh` uses it. |
| `SHA256SUMS` | Checking downloads | Checksums of the files above. |

> The Android files are **debug-signed** builds. The Mac app is **ad-hoc signed** and not notarized by Apple, so macOS warns you if you download it in a browser. The [one-line installer](#install-on-the-mac) avoids that warning.

## Quick start

**Cast to a Mac**

1. Install the Mac app. The easiest way, with no warning, is to paste this into Terminal:
   ```sh
   curl -fsSL https://raw.githubusercontent.com/eketeUg/beam/main/install.sh | sh
   ```
   Or use `Beam.dmg` (see [Install on the Mac](#install-on-the-mac)).
2. Open **Beam Receiver**.
3. Install `Beam-phone.apk` on your phone.
4. Put the phone and the Mac on the same Wi-Fi.
5. Open Beam on the phone. Your Mac shows up as a card. Tap it.
6. The first time, the phone asks for the **pairing code**. Type the 8-character code shown on the Mac, for example `K7QM-2WXD`.
7. Allow the screen-capture prompt (choose **Share entire screen**). The phone screen appears on the Mac, fullscreen.

Next time, step 6 is skipped: the phone remembers the Mac.

**Cast to a TV or monitor**

1. Plug an Android TV stick or box into the TV's HDMI port. Install `Beam-TV.apk` on it.
2. Open **Beam TV**. It shows its name, IP address and a pairing code.
3. On the phone, open Beam and tap the TV card. Type the pairing code the first time.

## Pairing

A screen only shows video from phones that paired with it. You pair once per phone and screen.

1. The Mac or TV shows a **pairing code** on its welcome screen, like `K7QM-2WXD`. It has 8 characters and never uses 0, O, 1, I, L or U, so it is easy to read across a room.
2. On the phone, tap the screen's card. Beam asks for the code. Type it (dashes and lowercase are fine) and tap **Pair and cast**.
3. Both sides save a secret key. From now on the phone connects to that screen without a code.

Rules that keep it safe:

- **A code works once.** After a phone pairs, the screen shows a new code.
- **Three wrong tries change the code.** Guessing does not work: there are about 650 billion codes.
- **The code never travels over the network.** Each side proves it knows the code without sending it (see [How pairing works](#how-pairing-works)).
- **Forgetting a phone:** reinstalling or clearing data on either side removes the saved key. The phone then asks for the code again.

## The three apps

### Beam (phone)

The sender. When it starts you see:

- **Screens nearby:** each Mac or TV found on your Wi-Fi, as a card. Tap one to start casting.
- **Enter address by hand:** for when automatic finding does not work (some routers block it).
- **More ways to beam:** USB cable mode, and second-screen mode.
- While casting: a card shows who you are casting to, whether sound is on, and three buttons: **Pause**, **Mute**, **Stop**.

### Beam TV (Android TV, stick or box)

The receiver for a TV. It listens for a phone, shows a welcome screen while it waits, and then plays the video fullscreen with sound. When the phone stops, it goes back to the welcome screen. It also runs on any Android phone or tablet, which is handy for testing.

### Beam Receiver (Mac)

The receiver for a Mac. Same job as Beam TV. It opens fullscreen on the screen you choose. It decodes video with Apple's hardware decoder (VideoToolbox), so it uses very little CPU.

## Ways to connect

| Mode | How | Delay | Notes |
|---|---|---|---|
| **Wi-Fi** | Both devices on the same network. Tap the screen card. | Low | 5 GHz Wi-Fi works best. |
| **USB cable** | Phone plugged into the Mac. Run `usb.sh`, then tap **USB cable to Mac**. | Lowest | Needs USB debugging and `adb`. No Wi-Fi needed. |
| **By address** | Type the receiver's IP, tap **Cast to this address**. | Low | Use when auto-finding fails. |
| **Second screen** | USB-C to HDMI cable from phone to TV. | None | Only for phones with video out. See [below](#second-screen-mode). |

### USB cable mode in detail

USB mode uses `adb reverse`, which makes the phone's own `127.0.0.1:47555` point to the Mac's port 47555. The stream then runs over the cable, still encrypted.

1. On the phone: Settings, About phone, tap **Build number** 7 times. Then Settings, Developer options, turn on **USB debugging**.
2. Plug the phone into the Mac. Tap **Allow** on the phone.
3. Install adb if you do not have it: `brew install android-platform-tools`.
4. Open Beam Receiver on the Mac.
5. Run `./usb.sh` from this repo.
6. In the phone app, tap **USB cable to Mac**.

## Use it on a monitor or TV

A plain monitor, like most Xiaomi, Dell or LG monitors, cannot run apps. Put a small Android TV device in between:

```
Phone  --Wi-Fi-->  Android TV stick  --HDMI-->  Monitor or TV
```

Any of these work: Chromecast with Google TV, Xiaomi TV Stick, Fire TV Stick, Nvidia Shield, or an Android TV box. Install `Beam-TV.apk` on it (see [Install on a TV](#install-on-a-tv-or-stick)).

If the monitor has no speakers, use its headphone jack, or put speakers on the stick.

Or use the Mac as the in-between: plug the monitor into the Mac, open Beam Receiver, and start it on that monitor with `--screen 1` (see [Mac options](#mac-options)).

### Second-screen mode

Some phones can send video out over a USB-C to HDMI cable (the feature is called DisplayPort Alt Mode). Samsung flagship phones, Pixel 8 and newer, and some Motorola phones can. **Most budget phones cannot**, for example the Galaxy A-series. A plain "USB to HDMI" adapter does not fix this, because those adapters need a driver that Android does not have.

If your phone can: plug the cable in, open Beam, tap **Play a video on a TV with HDMI cable**, choose a video file. It plays on the TV only, and the phone screen is your remote (play, pause, back 10 s, forward 10 s).

## Controls

**On the phone, while casting**

| Button | What it does |
|---|---|
| Pause | Freezes the picture on the receiver and stops sound. Resume sends a fresh frame. |
| Mute | Stops sound on the receiver. Video keeps going. |
| Stop | Ends the cast. |

The phone keeps playing sound too. Turn the phone volume down if you only want sound on the big screen.

**On the Mac receiver**

| Key | What it does |
|---|---|
| `Cmd+F` | Fullscreen on or off |
| `F` | Switch between fit (black bars, nothing cut) and fill (no bars, edges cut) |
| `S` | Show or hide live stats: frames per second, video Mbit/s, sound buffer, dropped sound, sound gaps |
| `Cmd+Q` | Quit |

### Mac options

Start the app from Terminal to pick a monitor or port:

```sh
"/Applications/Beam Receiver.app/Contents/MacOS/BeamReceiver" --screen 1
```

- `--screen N` opens on screen number N. The app prints the list (`screen 0: ...`, `screen 1: ...`) when it starts. 0 is the main screen.
- `--windowed` starts in a window instead of fullscreen.
- `--port N` listens on another port (default 47555). The phone app uses 47555, so only change this for testing.
- `--headless` runs without a window and prints the pairing code and what it receives. Used by the tests.

## Requirements

| | Needs |
|---|---|
| Phone | Android 10 (API 29) or newer. Sound capture needs Android 10+. |
| TV or stick | Android 8 (API 26) or newer, H.264 hardware decoder (all do). |
| Mac | macOS 13 or newer. |
| Network | Phone and receiver on the same Wi-Fi, with "client isolation" off. Or use USB mode. |

## Install

### Install on the phone

1. Download `Beam-phone.apk` to the phone.
2. Open it. Android asks to allow installs from this source. Allow it for your browser or file manager.
3. Tap **Install**. If Play Protect warns about an unknown app, choose **Install anyway**.
4. On first launch, allow **Notifications** and **Microphone**. The microphone permission is how Android lets an app capture sound that other apps play. Beam never records your microphone.

### Install on a TV or stick

Pick one way:

- **Over the network (adb):**
  1. On the TV: Settings, About, tap **Build** 7 times. Then Developer options, turn on **USB debugging** or **Network debugging**.
  2. On your computer: `adb connect TV_IP:5555` then `adb install Beam-TV.apk`.
- **USB stick:** copy `Beam-TV.apk` to a USB drive, plug it into the TV, open it with a file manager app on the TV.
- **Fire TV:** use the Downloader app, or `adb connect` as above.

### Install on the Mac

Pick one way.

**A. One line in Terminal (no warning)**

```sh
curl -fsSL https://raw.githubusercontent.com/eketeUg/beam/main/install.sh | sh
```

The [script](install.sh) is short, so read it first if you like. It:

1. downloads `Beam-Receiver-mac.zip` and `SHA256SUMS` from the latest release,
2. stops if the zip does not match its checksum,
3. quits a running Beam Receiver, and copies the new one to `/Applications`.

Run the same line again to update. macOS shows no warning, because files downloaded with `curl` are not marked as "downloaded from the internet". The checksum catches a broken download. It cannot catch a release that was replaced on GitHub, so only run installers from projects you trust.

**B. Disk image**

1. Download `Beam.dmg` and open it.
2. Drag **Beam Receiver** onto the **Applications** folder next to it.
3. Open Beam Receiver. macOS says it *could not verify* the app. Click **Done**, not Move to Bin.
4. Open **System Settings, Privacy & Security**. Scroll down and click **Open Anyway** next to "Beam Receiver was blocked". Enter your password and click **Open Anyway** again.

You do this once. On older macOS (14 and earlier), right-click the app and choose **Open** instead.

**After installing:** if macOS asks to allow incoming network connections, click **Allow**. If asked for Local Network access, allow it.

## Phone as a Mac screen

The other way around: the Mac sends its picture, the phone shows it.

| Mode | What you get |
|---|---|
| **Second screen** | macOS gets a new screen the size of your phone. Drag windows onto it. |
| **Mirror** | The phone shows your Mac's main screen. |

1. Open **Beam Receiver** on the Mac.
2. On the phone, open Beam and tap **Second screen** or **Mirror** under *Use this phone as a Mac screen*.
3. Pick your Mac, or **Mac over USB cable** (run `usb.sh` first). Type the pairing code the first time.
4. Turn the phone sideways. The Mac picture fills it.

Touch the phone to click. Drag to drag. Press Back on the phone, or **Stop** in the Mac menu bar (*Beam: phone screen*), to end it. The extra screen goes away by itself.

The first time, macOS asks for two permissions for **Beam Receiver** in System Settings, Privacy & Security:

| Permission | Needed for |
|---|---|
| Screen & System Audio Recording | Sending the picture |
| Accessibility | Touch to click |

Turn them on, then start again. Because Beam is not signed with an Apple ID, macOS may ask again after an update.

The second screen is 2x (Retina), so text is sharp. On a 2400x1080 phone, macOS sees a 1200x540 screen.

Second-screen mode uses Apple's virtual display classes (`CGVirtualDisplay`). They ship in macOS but are not public. Apps like DeskPad and BetterDisplay use them too. If a macOS update changes them, Beam shows a mirror instead.

## Updates

Every Beam app checks GitHub for a newer release each time it opens. When one is out, a banner says **Beam 0.x.y is out** with an **Update** button.

| App | Where the banner is | Update button does |
|---|---|---|
| Phone | Under the Beam title | Downloads `Beam-phone.apk`, checks it, opens Android's installer |
| TV | Top right of the welcome screen (use the remote's arrows) | Downloads `Beam-TV.apk`, checks it, opens the installer |
| Mac | Top right of the welcome screen (or Cmd+U) | Downloads the zip, checks it, swaps in the new app, reopens it |

Each download is checked against the release's `SHA256SUMS`. On Android it must also be signed with the same key as the app you have, or Beam refuses it. Only files from this repository's releases are used.

The first time on Android, Beam asks you to allow **Install unknown apps** for Beam. Turn it on, go back, and tap **Update** again. Android still asks you to confirm each install.

**Moving to 0.4.0 from an older version:** versions before 0.4.0 were signed with a different key on every build. Uninstall Beam (and Beam TV) once, then install 0.4.0 from the [Releases page](https://github.com/eketeUg/beam/releases/latest). From then on, updates install over the old app.

## Troubleshooting

**The phone does not list my Mac or TV.**
Both devices must be on the same Wi-Fi network. Some routers block devices from talking to each other (called client isolation, AP isolation, or a "guest network"). Turn it off, or use **Enter address by hand**, or USB mode. On the Mac, check that Beam Receiver is open and that macOS Firewall is not blocking it.

**It says "Could not connect".**
The receiver app must be open and showing its welcome screen. Check the IP address on that screen. A VPN on the phone or Mac can break local connections, so turn it off. On the Mac, if the welcome screen says *Can't listen on port 47555*, another Beam Receiver is already open: quit it.

**It says "Wrong pairing code".**
Type the code exactly as the screen shows it now. After 3 wrong tries the screen picks a new code, so look again.

**It asks for the pairing code again, though I paired before.**
One side forgot the key: the app was reinstalled, its data was cleared, or it is a new version from a different build. Type the code once more.

**Casting stops at once with "video encoder refused the settings".**
Your phone's video encoder rejected Beam's settings, even after Beam retried with simpler ones. Please open an issue with your phone model and Android version.

**The picture works but there is no sound.**
Look at the line under "Casting to" on the phone:
- *No sound: allow Microphone*: open phone Settings, Apps, Beam, Permissions, allow Microphone. Stop and start the cast again.
- *Sound is on* but nothing plays: check the volume and the output device of the Mac or TV.
- Some apps block capture of their sound (see [Limits](#limits-you-should-know)).

**The picture is black.**
The app you are showing blocks screen capture (Netflix, Disney+, banking apps and others). This is Android copy protection. Beam cannot and will not bypass it.

**The picture is cut or has bars.**
On the Mac press `F` to switch between fit and fill.

**Video stutters, lags or the sound crackles.**
Press `S` on the Mac to see live stats.
- *fps* well under 30 while the screen moves, or *sound gaps* going up: the network is too slow or uneven. Move closer to the router, use 5 GHz Wi-Fi, or switch to USB mode.
- *sound dropped* going up: sound arrives faster than the Mac plays it. Beam drops a little to stay in sync. This is normal now and then.
- If USB mode is smooth and Wi-Fi is not, the Wi-Fi is the cause.

Beam keeps at most about 70 ms of video and 160 ms of sound waiting, and skips older media, so delay should never grow to seconds.

**The Mac says "could not verify", "damaged" or "cannot be opened".**
The app is not notarized by Apple. Click **Done**, then **System Settings, Privacy & Security, Open Anyway**. Or install with the [one-line installer](#install-on-the-mac), which avoids the warning. Or, if you already have the app, run this once in Terminal: `xattr -dr com.apple.quarantine "/Applications/Beam Receiver.app"`.

**The TV shows nothing after the logo screen.**
Check that the decoder started: the welcome screen shows "Decoder error" if it did not. Report it with your TV model.

**USB mode says "no devices".**
Turn on USB debugging, plug in, and accept the prompt on the phone. Run `adb devices` and check that the phone is listed as `device`, not `unauthorized`.

## Limits you should know

- **Protected content is black and silent.** Apps that set Android's secure flag (Netflix, Prime Video, Disney+, most banking apps) cannot be captured. This is by design in Android.
- **Sound capture depends on the app.** Apps may opt out of audio capture. YouTube, local players, games and music apps normally work.
- **One phone at a time.** A new paired phone connecting replaces the old one on the screen.
- **Wi-Fi only on the same network.** There is no internet relay.
- **Debug-signed Android builds.** Not on Google Play yet.
- **Mac app is not notarized.** The DMG needs the Open Anyway step once. The one-line installer does not.
- **Delay.** Typical delay is low enough for videos, but not tuned for competitive gaming.

## Privacy and security

- Beam sends video and sound **directly** between your devices. There is no server, account, analytics or advertising.
- **Every stream is encrypted** with AES-256-GCM, using a fresh key for each connection. Someone watching your Wi-Fi sees only noise.
- **Only paired phones can cast.** A receiver refuses a phone that never typed its pairing code. A phone refuses a receiver that cannot prove it knows the code or the saved key, so a fake "MacBook Pro" on the network cannot trick it.
- **Changed packets are refused.** Each packet carries an authentication tag and a counter. A changed, replayed or reordered packet ends the connection.
- The saved keys live in the app's private storage. Android backup is off for both apps, so keys are not copied to the cloud.
- Android shows its own screen-capture prompt and a notification for the whole time Beam is casting. You can stop from the notification shade or from the app.
- Beam asks for the **Microphone** permission only because Android requires it for capturing sound from other apps (`AudioPlaybackCapture`). Beam does not open the microphone.

What it does **not** protect against:

- Someone who sees your pairing code (on the TV across the room) at the same moment you pair, and pairs a phone first. After you pair, the code changes, so this window is short.
- A phone or Mac that is already compromised.
- The receivers do not hide that they exist: anyone on the network can see "Beam - MacBook Pro" in the list, but cannot cast to it.

This design has not had an outside security review yet. Please report problems privately (see [Contributing](#contributing)).

### How pairing works

The phone and the receiver run one handshake on every connection:

1. Each side makes a one-time **P-256 key pair** and they swap public keys (ECDH). This gives both sides the same secret that no one watching can compute.
2. Each side mixes that secret with either the **pairing code** (first time) or the **saved key** (later), using HKDF-SHA256 and a hash of everything sent so far.
3. The phone sends an HMAC-SHA256 proof. The receiver checks it and sends its own proof back. Neither proof reveals the code. A wrong code gives a wrong proof, and nothing else leaks.
4. Both sides derive the **session key** for AES-256-GCM. After a code pairing they also derive the **saved key** that skips the code next time.

Because the ECDH secret is new every time, a recorded session cannot be decrypted later, even by someone who learns the pairing code afterwards.

## How it works

```
 PHONE (Beam)                                        RECEIVER (Mac or TV)
 ------------                                        --------------------
 MediaProjection  --> screen frames
        |
 MediaCodec (H.264 encoder, hardware)
        |
 AudioPlaybackCapture --> PCM 48k stereo
        |
 pairing handshake  <------ TCP :47555 ------>  pairing handshake
 AES-256-GCM seal   ------- same socket ----->  AES-256-GCM open
                                                    |
                                                 video: hardware H.264 decoder
                                                 audio: PCM player
                                                    |
 NsdManager  <---- Bonjour (_beam._tcp) ----   advertises itself, fullscreen display
```

- **Capture.** `MediaProjection` gives a virtual display. Its surface is the input of a hardware H.264 `MediaCodec` encoder, so frames never pass through the CPU.
- **Rotation.** The service watches the screen size. When it changes, it builds a new encoder at the new size and points the same virtual display at it. The new stream starts with fresh SPS/PPS headers, and the receiver rebuilds its decoder.
- **Encoder fallback.** If a phone's encoder refuses the low-latency options, Beam retries with only the required settings.
- **Audio.** `AudioRecord` with an `AudioPlaybackCaptureConfiguration` reads what other apps play, as raw 16-bit PCM, in 20 ms chunks.
- **Transport.** One TCP connection carries the handshake and both streams. `TCP_NODELAY` is on. The receiver drops audio or video when it falls behind, to stay live instead of building up delay.
- **Crypto.** Android uses the platform's `javax.crypto` (shared code in `android/core`). The Mac uses Apple's CryptoKit. No crypto library is bundled.
- **Finding screens.** Receivers register a Bonjour/mDNS service `_beam._tcp`. The phone uses Android's `NsdManager` to find it.
- **Mac playback.** Annex-B H.264 is converted to AVCC sample buffers and shown through `AVSampleBufferDisplayLayer` with "display immediately" set. Audio goes through `AVAudioEngine`.
- **TV playback.** `MediaCodec` decodes straight into a `SurfaceView`. `AudioTrack` plays the sound on its own thread so audio never blocks video.
- **USB.** `adb reverse tcp:47555 tcp:47555` makes the phone's localhost point to the Mac.

## The wire protocol

Version 2. Simple on purpose, so you can write your own receiver (Linux, Windows, a Raspberry Pi). `android/core` is the reference code.

One TCP connection to port **47555**. Every message is a frame:

```
+----------------+----------+---------------------+
| length (u32 BE)| type (u8)| payload (length - 1)|
+----------------+----------+---------------------+
```

`length` counts the type byte plus the payload. Frames larger than 8,000,000 bytes are refused.

### Handshake

| Step | Type | Direction | Payload |
|---|---|---|---|
| HELLO | `0x20` | phone to receiver | version `2` (1 byte), phone id (16), phone public key (65, uncompressed P-256) |
| SERVER_HELLO | `0x21` | receiver to phone | receiver id (16), receiver public key (65), nonce (16), knows-this-phone flag (1) |
| AUTH | `0x22` | phone to receiver | mode (1: `0` = pairing code, `1` = saved key), proof (32) |
| ACCEPT | `0x23` | receiver to phone | proof (32) |
| REJECT | `0x24` | receiver to phone | reason (1: `1` wrong code, `2` unknown phone, `4` wrong version) |

### Phone as a Mac screen

After the handshake, the phone's first sealed frame can be a display request instead of media. Then the Mac sends.

| Message | Type | Direction | Key | Payload |
|---|---|---|---|---|
| DISPLAY_REQ | `0x30` | phone to Mac | session | mode (1: `0` mirror, `1` extend), width (u32), height (u32), in pixels |
| TOUCH | `0x31` | phone to Mac | session | action (1: `0` down, `1` move, `2` up), x (f32), y (f32), 0 to 1 of the picture |
| KEYFRAME | `0x32` | phone to Mac | session | empty: send a full frame |
| video | `0` | Mac to phone | display | H.264 Annex-B, SPS and PPS before key frames |
| DISPLAY_ERR | `0x34` | Mac to phone | display | UTF-8 message to show |

`display = HKDF(ikm = session, salt = "beam-display", info = "beam display v2")`. Each direction has its own key and its own counter, so no nonce is ever used twice.

Key schedule (all HKDF-SHA256, 32-byte output; `‖` means joined):

```
T        = SHA-256("beam2" ‖ phoneId ‖ receiverId ‖ phonePub ‖ receiverPub ‖ nonce)
shared   = ECDH(P-256)
secret   = pairing code as ASCII (mode 0)  or  saved key (mode 1)
auth     = HKDF(ikm = secret ‖ shared, salt = T, info = "beam auth v2")
proofC   = HMAC-SHA256(auth, "C" ‖ T)        phone's proof
proofS   = HMAC-SHA256(auth, "S" ‖ T)        receiver's proof
session  = HKDF(ikm = auth, salt = T, info = "beam session v2")
savedKey = HKDF(ikm = auth, salt = T, info = "beam ltk v2")   (mode 0 only)
```

A phone may hang up right after SERVER_HELLO. The app does this to learn whether it is already paired before asking for a code.

### Media

After ACCEPT, every frame payload is `AES-256-GCM(session, nonce, plaintext, aad = type byte)`, with a 16-byte tag at the end. The nonce is 4 zero bytes then a 64-bit big-endian counter that starts at 0 and goes up by one for every frame the phone sends.

| type | plaintext |
|---|---|
| `0` | H.264, Annex-B (start codes `00 00 00 01`). The first frame carries SPS and PPS. Key frames may repeat them. |
| `1` | Raw PCM, 16-bit little-endian, 48000 Hz, 2 channels, interleaved. 3840 bytes = 20 ms. |

Rules for receivers:

- If a frame fails to decrypt, close the connection.
- Read SPS (NAL type 7) and PPS (type 8) from the stream. If they change, rebuild the decoder. This is how rotation works.
- Drop old audio instead of queueing it, to stay in sync.
- Show a new pairing code after each successful code pairing, and after 3 wrong codes.

Discovery: advertise a Bonjour service of type `_beam._tcp` on port 47555. The service name is shown on the phone. A name with "TV" in it gets a TV icon.

## Project layout

```
beam/
|-- README.md
|-- LICENSE
|-- usb.sh                       USB mode: adb reverse
|-- install.sh                   one-line Mac installer (checks SHA256SUMS)
|-- .github/workflows/build.yml  CI: tests, builds, releases
|-- docs/
|   |-- icon.png                 logo
|   |-- shots/                   README screenshots and the scripts that take them
|   `-- video/                   demo videos (make_demo.py) and the README GIF (make_gif.sh)
|-- mac/                         Beam Receiver (Swift, AppKit, CryptoKit, no dependencies)
|   |-- Sources/CastReceiver/
|   |   |-- main.swift           window, welcome screen, pairing code, TCP server, keys
|   |   |-- Secure.swift         handshake, pairing store, AES-GCM
|   |   |-- H264Feeder.swift     Annex-B to CMSampleBuffer, display layer
|   |   |-- AudioPlayer.swift    PCM playback with AVAudioEngine
|   |   |-- DisplaySession.swift phone as Mac screen: virtual screen, capture, H.264 encode, touch
|   |   |-- Updater.swift        in-app update
|   |   `-- Bridge.h             Apple's virtual display classes (not public)
|   |-- make_app.sh              builds the universal "Beam Receiver.app"
|   |-- make_dmg.sh              builds Beam.dmg (app + Applications shortcut)
|   |-- make_icon.py             draws the icon, makes Beam.icns
|   |-- snapshot.sh              saves the welcome screen as a PNG
|   `-- test_interop.sh          Swift receiver vs Kotlin phone test
`-- android/                     Gradle project (Kotlin, no libraries)
    |-- core/                    shared protocol: crypto, handshake, frames (plain JVM)
    |   `-- src/main/kotlin/dev/cast/core/
    |       |-- Crypto.kt                constants, HKDF, ECDH, AES-GCM channel
    |       |-- Handshake.kt             phone side and receiver side
    |       `-- Dev.kt                   self-test and a fake phone for tests
    |-- app/                     Beam (phone sender)
    |   `-- src/main/java/dev/cast/
    |       |-- MainActivity.kt          screen list, pairing dialog, casting card, logo screen
    |       |-- CastService.kt           handshake, capture, encode, encrypt, rotation, audio
    |       |-- Keys.kt                  phone id and saved keys
|       |-- DisplayActivity.kt       phone as Mac screen: fullscreen picture, touch to click
|       |-- H264Player.kt            live H.264 player
    |       |-- SecondScreenActivity.kt  HDMI second-screen player
    |       |-- RingsView.kt             animated rings
    |       `-- Ui.kt                    colors, cards, buttons
    `-- tv/                      Beam TV (receiver)
        `-- src/main/java/dev/cast/tv/
            |-- TvActivity.kt            server, pairing, decoder, audio, welcome screen
            `-- RingsView.kt
```

There are no third-party libraries. Everything uses the Android and Apple system frameworks.

## Build from source

### Mac receiver

Needs Xcode command line tools (`xcode-select --install`).

```sh
cd mac
./make_app.sh           # builds "Beam Receiver.app" (Apple silicon + Intel)
./make_dmg.sh           # optional: builds build/Beam.dmg
open "Beam Receiver.app"
```

### Android apps

Needs Android Studio (or JDK 17+ and Gradle 8.7+) and Android SDK 34.

```sh
cd android
gradle :app:assembleDebug :tv:assembleDebug
# phone: app/build/outputs/apk/debug/app-debug.apk
# tv:    tv/build/outputs/apk/debug/tv-debug.apk
```

Or open the `android/` folder in Android Studio and press Run.

If `services.gradle.org` is blocked on your network, download the Gradle distribution from another mirror, unpack it, and in Android Studio use Settings, Build Tools, Gradle, **Use Gradle from: Specified location**.

## Tests and CI

| Test | Command | Checks |
|---|---|---|
| Protocol self-test | `cd android && gradle :core:run --args=selftest` | probe, missing code, wrong code, pairing, 5 encrypted packets, resume with saved key, stale key, tampered packet |
| Interop | `sh mac/test_interop.sh` | the real Swift receiver against the Kotlin phone code: wrong code, pairing, decrypting video and audio, refusing a tampered packet, code change, resume, and phone-as-screen (mirror and extend: encrypted H.264 frames back to the phone, touch, key frame request) |

[GitHub Actions](.github/workflows/build.yml) runs both tests on every push and pull request. It also builds both APKs and the universal Mac app, and keeps them as downloadable build artifacts.

**Make a release:**

1. Put the new version in the [`VERSION`](VERSION) file (for example `0.4.1`) and merge it.
2. Push a tag with the same version:
   ```sh
   git tag v0.4.1
   git push origin v0.4.1
   ```

CI builds all apps with that version and publishes a GitHub Release with `Beam-phone.apk`, `Beam-TV.apk`, `Beam.dmg`, `Beam-Receiver-mac.zip` and `SHA256SUMS`. Installed apps then offer the update. The version must go up every release, or Android refuses the update.

### Signing key

Android apps are signed with one fixed key, so new versions install over old ones.

| Where | What |
|---|---|
| Your Mac | `~/.beam-signing/beam-release.jks` and `keystore.properties` (password) |
| GitHub | repository secrets `BEAM_KEYSTORE_B64` and `BEAM_KEYSTORE_PASSWORD` |

Local builds use the key in `~/.beam-signing` when it is there. Without it they use the normal debug key. CI refuses to publish a release without the key secrets.

**Back up `~/.beam-signing` somewhere safe and private.** If the key is lost, no future version can update installed apps: everyone would have to uninstall and reinstall. Never commit it to the repository.

## Roadmap

- [x] Encrypted stream and a pairing code
- [x] Automatic builds and releases
- [ ] "Forget this screen" and a list of paired phones on the receiver
- [ ] Notification buttons for pause, mute and stop
- [ ] Windows and Linux receivers
- [ ] Choose quality (resolution, frame rate, bit rate) in the phone app
- [ ] Release-signed build and Google Play listing
- [ ] Notarized, signed Mac app
- [ ] Phone-as-remote for the TV (play, pause from the TV remote)
- [ ] Cast a single app or a video file, not the whole screen
- [ ] Sound-only mode to send phone sound to the Mac

## Contributing

Issues and pull requests are welcome. Please include your phone model, Android version, receiver type, and the exact message you see when you report a bug. Keep the code free of third-party dependencies unless there is a strong reason.

**Security problems:** please do not open a public issue. Use [private vulnerability reporting](https://github.com/eketeUg/beam/security/advisories/new) instead.

## License

[MIT](LICENSE)
