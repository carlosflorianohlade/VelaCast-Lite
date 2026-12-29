# Provenance

VelaCast Lite is an independent Android TV application. It compiles the original
[UxPlay](https://github.com/FDH2/UxPlay) library from source. It is not
affiliated with UxPlay, Apple or any television manufacturer. AirPlay is a
trademark of Apple Inc. The exact source identifiers and archive checksums
are in [sources.lock](sources.lock).

| Component | Origin | License |
| --- | --- | --- |
| UxPlay 1.73.7 receiver | [FDH2/UxPlay](https://github.com/FDH2/UxPlay/tree/df67c212a433cf6dda3676dd40c097900d24e645) | [GPLv3](LICENSE), including [PlayFair](licenses/playfair.md) and files with [LGPL](licenses/LGPL-2.1.txt) notices |
| UxPlay PIN setup and verification | [FDH2/UxPlay 026f9ba](https://github.com/FDH2/UxPlay/tree/026f9ba0a59d41002958e32f594c50d4be12c687) | [GPLv3](LICENSE) and [LGPL](licenses/LGPL-2.1.txt) file notices |
| llhttp inside UxPlay | [nodejs/llhttp](https://github.com/nodejs/llhttp) | [MIT](licenses/llhttp.txt) |
| libplist 2.9.1 library | [libimobiledevice/libplist](https://github.com/libimobiledevice/libplist/tree/dcf76c448032c1156165a77a10974405f9eb4988) | [LGPL-2.1-or-later](licenses/LGPL-2.1.txt) |
| OpenSSL libcrypto 3.5.10 | [OpenSSL](https://github.com/openssl/openssl/releases/tag/openssl-3.5.10) | [Apache-2.0](licenses/OpenSSL.txt) |
| Kotlin stdlib 2.0.21 | [JetBrains](https://github.com/JetBrains/kotlin/tree/v2.0.21/libraries/stdlib) | [Apache-2.0](licenses/Kotlin.txt), [notice](licenses/Kotlin-NOTICE.txt) |

The respective authors retain copyright. The original source archives
preserve their individual notices. Thanks to the UxPlay maintainers and the
earlier RPiPlay, AirplayServer and Shairplay contributors. Changes to the
build copy of UxPlay are implemented in scripts/adapt.py. The Android UI,
JNI adapter, network policy and playback code are maintained here.
