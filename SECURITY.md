# Security and privacy

Use this receiver on a **trusted home LAN**. Anyone on the local link may
see the discovery advertisement and initiate a request. A four-digit PIN
is intended for short, attended sessions. Cancel an unexpected request
with the remote. Do not expose ports or forward multicast between networks.

## Data flow

The Android launcher opens one receiver. The app asks the OS to advertise
_airplay._tcp and _raop._tcp. Discovery exposes a generic name, capabilities,
a temporary device identifier, a public pairing key, ports and network
addresses. The OS may also announce a system hostname. Android 13 and above
allow the app to select the network for [NSD](https://developer.android.com/reference/android/net/nsd/NsdServiceInfo#setNetwork(android.net.Network)).
Older versions rely on OS interface selection for advertisements.

The native listener binds to the active private IPv4 address. The app
rejects VPN transport and requires Wi-Fi or Ethernet. Native wrappers in
[native/local.c](native/local.c) restrict accepted peers and UDP destinations
to the connected RFC 1918 prefix, excluding the TV itself, the reported
default gateway, network and broadcast addresses. They block outbound
connect calls, IPv6 listeners and hostname resolution in the linked receiver.
Once a PIN is requested, the first sender address is selected for that
receiver lifetime. An address alone does not authenticate a device.

The app generates a new PIN, local identifier and ephemeral pairing state
for each listening session. A PIN request has a 60-second UI timeout and
a budget of nine setup messages across the session. A completed PIN exchange
and a successful pair-verify are both required on the same RTSP connection before SETUP. Playback also checks
the paired state. The idle discovery timeout is ten minutes. Leaving the
foreground cancels playback, unregisters discovery and schedules server
shutdown. An unpaired startup or reconnection may require pressing OK.

No intentional recording, analytics, external crash SDK, saved pairing list,
media files or PIN logging. The system can retain diagnostic information.
Media and keys occupy memory during operation. Closing releases resources
without promising forensic memory erasure. FLAG_SECURE and a secure
SurfaceView request OS capture protection. Mirroring still shows whatever
appears on the sender, including notifications. Consider enabling Focus.

## Scope of protections

- The manifest requests INTERNET for local IP sockets and ACCESS_NETWORK_STATE
  for the active interface. Backup and debugging are disabled.
  [Android cleartext policy](https://developer.android.com/guide/topics/manifest/application-element#usesCleartextTraffic)
  does not enforce a firewall on native sockets.
- The app has no HTTP media loader. The phone and online services it uses
  retain their usual network access. The TV OS and other apps may independently
  reach the Internet. For enforceable egress isolation, deny Internet traffic
  from the TV at the router, including IPv6, while retaining local connectivity.
  Confirm the rule with router counters during real playback.
- The native code shares the app process and handles network input before
  authentication. Treat it as sensitive, keep dependencies updated and avoid
  untrusted networks. This project has not received an independent security audit.
- The checked-in build transforms in [scripts/adapt.py](scripts/adapt.py)
  apply to pinned UxPlay sources. They restrict control to RTSP, limit a
  control request to 512 KiB and a mirror payload to 2 MiB, keep the RTSP
  and mirror listeners alive when a disallowed peer is rejected in accept,
  disable legacy passwordless `/pair-setup`, and allow only `OPTIONS`,
  `/info`, `/pair-pin-start`, `/pair-setup-pin` and `/pair-verify` until
  both upstream pairing checks succeed on the connection. The build uses
  the pairing module and associated RTSP handlers from UxPlay commit
  026f9ba alongside the 1.73.7 receiver. This incorporates the upstream
  PIN framing fix. Registered clients are explicitly rejected by callback,
  so `pair-verify` only accepts the key bound during `pair-setup-pin` on
  the current connection. The application stores no trusted-client database.
  The JNI layer bounds media transfers. The video queue holds up to 45
  packets or 8 MiB, whichever comes first. The audio queue holds 48 packets.
  On video overload, the receiver discards the backlog and waits for a new
  key picture. Local Android activity diagnostics report the codec, resolution,
  backlog resets and failure category. They omit frame data and sender details.
- The host integration test allows loopback only in the non-Android test
  build. The separate network policy test compiles production address rules.
  [Verification instructions](docs/BUILD.md) describe what still needs hardware.

## Reporting

Use GitHub private vulnerability reporting if enabled on the repository,
or contact its maintainer privately. Omit PINs, keys, personal media,
packet captures, real IP addresses, device names and unredacted logs.
