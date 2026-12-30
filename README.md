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
</p>

---

## Table of contents

1. [What Beam does](#what-beam-does)
2. [Downloads](#downloads)
3. [Quick start](#quick-start)
4. [The three apps](#the-three-apps)
5. [Ways to connect](#ways-to-connect)
6. [Use it on a monitor or TV](#use-it-on-a-monitor-or-tv)
7. [Controls](#controls)
8. [Requirements](#requirements)
9. [Troubleshooting](#troubleshooting)
10. [Limits you should know](#limits-you-should-know)
11. [Privacy and security](#privacy-and-security)
12. [How it works](#how-it-works)
13. [The wire protocol](#the-wire-protocol)
14. [Project layout](#project-layout)
15. [Build from source](#build-from-source)
16. [Roadmap](#roadmap)
17. [Contributing](#contributing)
18. [License](#license)

---

## What Beam does

Beam sends what is on your Android phone to a bigger screen, live, with sound.

You can watch a video from your phone fullscreen on your MacBook, on an external monitor plugged into the MacBook, or on any TV or monitor that has an Android TV stick or box on its HDMI port.

- **Video:** your whole phone screen, up to 1920 pixels on the long side, 60 frames per second, H.264 at 12 Mbit/s.
- **Sound:** the phone's media sound, 48 kHz stereo.
- **Rotation:** turn the phone and the picture turns with it.
- **Finds screens by itself:** open Beam on a Mac or TV and the phone lists it. No typing IP addresses.
- **Two ways to connect:** Wi-Fi, or a USB cable (lowest delay, no Wi-Fi needed).
- **Pause and mute** from the phone.
- **Second-screen mode:** on phones that support video out over USB-C, play a video file on a TV with a cable, and use the phone as the remote.

## Downloads

Get the files from the [Releases page](https://github.com/eketeUg/beam/releases/latest).

| File | For | What it is |
|---|---|---|
| `Beam-phone.apk` | Your Android phone | The sender. Shows the screen list and the casting controls. |
| `Beam-TV.apk` | Android TV, Google TV, Fire TV stick, any Android box | The receiver for a TV or monitor. |
| `Beam-Receiver-mac.zip` | MacBook, iMac, Mac mini | The receiver for a Mac and its monitors. Apple silicon and Intel. |

> The Android files are **debug-signed** builds, and the Mac app is **ad-hoc signed** (not notarized). Your phone and Mac will warn you the first time. See [Install](#install) for the exact steps.

## Quick start

**Cast to a Mac**

1. Unzip `Beam-Receiver-mac.zip`. Drag **Beam Receiver** to Applications.
2. Right-click it, choose **Open**, then **Open** again. You only do this once.
3. Install `Beam-phone.apk` on your phone.
4. Put the phone and the Mac on the same Wi-Fi.
5. Open Beam on the phone. Your Mac shows up as a card. Tap it.
6. Allow the screen-capture prompt. The phone screen appears on the Mac, fullscreen.

**Cast to a TV or monitor**

1. Plug an Android TV stick or box into the TV's HDMI port. Install `Beam-TV.apk` on it.
2. Open **Beam TV**. It shows a welcome screen with its name and IP address.
3. On the phone, open Beam and tap the TV card.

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

USB mode uses `adb reverse`, which makes the phone's own `127.0.0.1:5555` point to the Mac's port 5555. The stream then runs over the cable.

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
| `Cmd+Q` | Quit |

### Mac options

Start the app from Terminal to pick a monitor or port:

```sh
"/Applications/Beam Receiver.app/Contents/MacOS/BeamReceiver" --screen 1 --port 5555
```

- `--screen N` opens on screen number N. The app prints the list (`screen 0: ...`, `screen 1: ...`) when it starts. 0 is the main screen.
- `--port N` listens on another port (default 5555). The phone app uses 5555, so only change this for testing.

## Requirements

| | Needs |
|---|---|
| Phone | Android 10 (API 29) or newer. Sound capture needs Android 10+. |
| TV or stick | Android 8 (API 26) or newer, H.264 hardware decoder (all do). |
| Mac | macOS 12 or newer. |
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

1. Unzip `Beam-Receiver-mac.zip`. Drag **Beam Receiver.app** to Applications.
2. The first time, **right-click, Open, Open**. macOS blocks double-click on apps that are not notarized. If it still refuses, go to System Settings, Privacy and Security, and click **Open Anyway**.
3. If macOS asks to allow incoming network connections, click **Allow**. If asked for Local Network access, allow it.

## Troubleshooting

**The phone does not list my Mac or TV.**
Both devices must be on the same Wi-Fi network. Some routers block devices from talking to each other (called client isolation, AP isolation, or a "guest network"). Turn it off, or use **Enter address by hand**, or USB mode. On the Mac, check that Beam Receiver is open and that macOS Firewall is not blocking it.

**It says "Could not connect".**
The receiver app must be open and showing its welcome screen. Check the IP address on that screen. A VPN on the phone or Mac can break local connections, so turn it off.

**The picture works but there is no sound.**
Look at the line under "Casting to" on the phone:
- *No sound: allow Microphone*: open phone Settings, Apps, Beam, Permissions, allow Microphone. Stop and start the cast again.
- *Sound is on* but nothing plays: check the volume and the output device of the Mac or TV.
- Some apps block capture of their sound (see [Limits](#limits-you-should-know)).

**The picture is black.**
The app you are showing blocks screen capture (Netflix, Disney+, banking apps and others). This is Android copy protection. Beam cannot and will not bypass it.

**The picture is cut or has bars.**
On the Mac press `F` to switch between fit and fill.

**Video stutters.**
Move closer to the router, use 5 GHz Wi-Fi, or switch to USB mode. Casting 60 fps at 12 Mbit/s needs a stable network.

**The Mac shows "damaged" or "cannot be opened".**
The app is not notarized. Right-click, Open. Or in Terminal: `xattr -dr com.apple.quarantine "/Applications/Beam Receiver.app"`.

**The TV shows nothing after the logo screen.**
Check that the decoder started: the welcome screen shows "Decoder error" if it did not. Report it with your TV model.

**USB mode says "no devices".**
Turn on USB debugging, plug in, and accept the prompt on the phone. Run `adb devices` and check that the phone is listed as `device`, not `unauthorized`.

## Limits you should know

- **Protected content is black and silent.** Apps that set Android's secure flag (Netflix, Prime Video, Disney+, most banking apps) cannot be captured. This is by design in Android.
- **Sound capture depends on the app.** Apps may opt out of audio capture. YouTube, local players, games and music apps normally work.
- **One phone at a time.** A new phone connecting replaces the old one on the TV.
- **Wi-Fi only on the same network.** There is no internet relay.
- **Debug-signed Android builds.** Not on Google Play yet.
- **Mac app is not notarized.** Needs the right-click, Open step.
- **Delay.** Typical delay is low enough for videos, but not tuned for competitive gaming.

## Privacy and security

- Beam sends video and sound **directly** between your devices. There is no server, account, analytics or advertising.
- The stream is **not encrypted and not authenticated** in this version. Anyone on the same network who knows the receiver's address could send video to your receiver, and someone who can sniff your network could watch the stream. Use only on networks you trust. Do not use on public Wi-Fi. USB mode keeps everything on the cable.
- Android shows its own screen-capture prompt and a notification for the whole time Beam is casting. You can stop from the notification shade or from the app.
- Beam asks for the **Microphone** permission only because Android requires it for capturing sound from other apps (`AudioPlaybackCapture`). Beam does not open the microphone.
- Encryption and a pairing code are on the [roadmap](#roadmap).

## How it works

```
 PHONE (Beam)                                      RECEIVER (Mac or TV)
 ------------                                      --------------------
 MediaProjection  --> screen frames
        |
 MediaCodec (H.264 encoder, hardware)   ---- TCP :5555 ---->  parse packets
        |                                                         |
 AudioPlaybackCapture --> PCM 48k stereo ---- same socket --->  video: hardware H.264 decoder
                                                                  audio: PCM player
                                                                  |
 NsdManager  <---- Bonjour (_beam._tcp) ----  advertises itself   fullscreen display
```

- **Capture.** `MediaProjection` gives a virtual display. Its surface is the input of a hardware H.264 `MediaCodec` encoder, so frames never pass through the CPU.
- **Rotation.** The service watches the screen size. When it changes, it builds a new encoder at the new size and points the same virtual display at it. The new stream starts with fresh SPS/PPS headers, and the receiver rebuilds its decoder.
- **Audio.** `AudioRecord` with an `AudioPlaybackCaptureConfiguration` reads what other apps play, as raw 16-bit PCM, in 20 ms chunks.
- **Transport.** One TCP connection carries both streams. `TCP_NODELAY` is on. The receiver drops audio or video when it falls behind, to stay live instead of building up delay.
- **Finding screens.** Receivers register a Bonjour/mDNS service `_beam._tcp`. The phone uses Android's `NsdManager` to find it.
- **Mac playback.** Annex-B H.264 is converted to AVCC sample buffers and shown through `AVSampleBufferDisplayLayer` with "display immediately" set. Audio goes through `AVAudioEngine`.
- **TV playback.** `MediaCodec` decodes straight into a `SurfaceView`. `AudioTrack` plays the sound on its own thread so audio never blocks video.
- **USB.** `adb reverse tcp:5555 tcp:5555` makes the phone's localhost point to the Mac.

## The wire protocol

Simple on purpose, so you can write your own receiver (Linux, Windows, a Raspberry Pi) in an afternoon.

Everything flows from the phone to the receiver over one TCP connection to port **5555**. Each packet:

```
+----------------+----------+---------------------+
| length (u32 BE)| type (u8)| payload (length - 1)|
+----------------+----------+---------------------+
```

`length` counts the type byte plus the payload.

| type | payload |
|---|---|
| `0` | H.264, Annex-B (start codes `00 00 00 01`). Key frames carry SPS and PPS in front. |
| `1` | Raw PCM, 16-bit little-endian, 48000 Hz, 2 channels, interleaved. 3840 bytes = 20 ms. |

Rules for receivers:

- Read SPS (NAL type 7) and PPS (type 8) from the stream. If they change, rebuild the decoder. This is how rotation works.
- Decode on key frames first. A new connection starts with a key frame.
- Drop old audio instead of queueing it, to stay in sync.

Discovery: advertise a Bonjour service of type `_beam._tcp` on port 5555. The service name is shown on the phone.

## Project layout

```
beam/
|-- README.md
|-- LICENSE
|-- usb.sh                       USB mode: adb reverse
|-- docs/icon.png                logo
|-- mac/                         Beam Receiver (Swift, AppKit, no dependencies)
|   |-- Sources/CastReceiver/
|   |   |-- main.swift           window, welcome screen, TCP server, keys
|   |   |-- H264Feeder.swift     Annex-B to CMSampleBuffer, display layer
|   |   `-- AudioPlayer.swift    PCM playback with AVAudioEngine
|   |-- make_app.sh              builds "Beam Receiver.app"
|   |-- make_icon.py             draws the icon, makes Beam.icns
|   `-- Beam.icns
`-- android/                     Gradle project (Kotlin, no libraries)
    |-- app/                     Beam (phone sender)
    |   `-- src/main/java/dev/cast/
    |       |-- MainActivity.kt          screen list, casting card, logo screen
    |       |-- CastService.kt           capture, encode, send, rotation, audio
    |       |-- SecondScreenActivity.kt  HDMI second-screen player
    |       |-- RingsView.kt             animated rings
    |       `-- Ui.kt                    colors, cards, buttons
    `-- tv/                      Beam TV (receiver)
        `-- src/main/java/dev/cast/tv/
            |-- TvActivity.kt            server, decoder, audio, welcome screen
            `-- RingsView.kt
```

There are no third-party libraries. Everything uses the Android and Apple system frameworks.

## Build from source

### Mac receiver

Needs Xcode command line tools (`xcode-select --install`).

```sh
cd mac
./make_app.sh           # builds "Beam Receiver.app"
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

## Roadmap

- [ ] Encrypted stream and a pairing code (first priority)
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

## License

[MIT](LICENSE)
