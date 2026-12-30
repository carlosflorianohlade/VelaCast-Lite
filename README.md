# VelaCast Lite

A foreground screen mirroring receiver for ARM Android TV. Open the app,
choose **VelaCast Lite** in Screen Mirroring on an Apple device, then enter the
temporary code shown on the TV. Press **OK** to stop. After a session ends,
press **OK** again to listen with a new identity.

[Guida in italiano](docs/ITALIANO.md) · [Security](SECURITY.md) · [Build and release](docs/BUILD.md)

![VelaCast Lite receiver interface preview](docs/preview.png)

*Interface preview rendered on a desktop. The TV supplies its own system font.*

**1.0.0-rc6** builds on the verified Android TV mirroring and rotation
release with hardened pre-authentication RTSP gating, explicit rejection of
unregistered keys during pair verification, and non-fatal rejection of
disallowed LAN peers. Host tests also cover portrait and landscape changes
under decoder load, where an overloaded video queue resynchronizes at a key
picture while the authenticated session and audio continue.

## What it does

- Uses the [original UxPlay receiver library](https://github.com/FDH2/UxPlay/tree/df67c212a433cf6dda3676dd40c097900d24e645)
  with the [upstream pairing update](https://github.com/FDH2/UxPlay/tree/026f9ba0a59d41002958e32f594c50d4be12c687) and Android network policy. Kotlin handles discovery,
  UI and playback through Android NSD, MediaCodec, SurfaceView and AudioTrack.
- Requests up to 1920 × 1080 at 60 fps. A decoder capability check selects
  30 or 60 fps and enables HEVC where supported. The sender chooses the actual stream.
- Keeps the video surface mounted during rotation. A format change rebuilds
  the video decoder at a fresh set of headers while audio continues.
- Targets stereo AAC-ELD and AAC-LC at 44.1 kHz. PCM and platform ALAC paths
  are included. Codec support varies by TV. There is no bundled software decoder.
- Listens on a private IPv4 Wi-Fi or Ethernet network while the app is visible.
  No account, ads, analytics, background service, browser or Internet video fetcher.

## Try it

Use Android TV 8.0 or newer with **armeabi-v7a** or **arm64-v8a**.
Install the signed APK from a trusted source after verifying its checksum
and certificate. With an authorized ADB target, run the following from the
checkout with the SDK environment described in [BUILD.md](docs/BUILD.md).

```sh
adb devices
scripts/install SERIAL /path/to/VelaCast-Lite-1.0.0-rc6.apk
```

Connect both devices to the same trusted private network with multicast DNS
and device-to-device traffic enabled. Open Control Center on the Apple device
and use **Screen Mirroring**. Keep the receiver open. Turn off TV debugging
after installation.

The phone can stream a video online while mirroring. Direct URL playback,
HLS handoff and music-only sessions are outside the scope of this app.
Some video services block screen capture or display a black screen for
protected content. Use a personal video as a first test. If the receiver
does not appear, check network isolation, VPN status and other active
receivers. Press OK to stop an idle receiver and OK again to retry.

## Source and licenses

This is an independent Android implementation. It uses no code from AirPlayer.
See [third-party credits](THIRD_PARTY.md) and [the GPLv3 license](LICENSE).
Build inputs are pinned by SHA-256. The release procedure packages the
corresponding source alongside the APK. Please keep personal device and
network details out of public issues.
