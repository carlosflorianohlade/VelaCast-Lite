# Build and release

## Tools

Use Linux x86-64, a JDK 21 with JAVA_HOME and PATH configured, Bash,
Python 3, Perl, Make, a C compiler, pkg-config, OpenSSL and development
headers, curl, unzip, GNU tar, gzip, Git and standard Unix utilities.
Install the following Android SDK packages after reviewing the
[SDK terms](https://developer.android.com/studio/terms).
Set ANDROID_HOME to the SDK root.

```sh
sdkmanager "platform-tools" "platforms;android-35" "build-tools;35.0.0" \
  "ndk;27.0.12077973" "cmake;3.22.1"
export PATH="$JAVA_HOME/bin:$ANDROID_HOME/platform-tools:$PATH"
```

The build calls CMake, Ninja, kotlinc, aapt2, D8, zipalign and apksigner
directly. No Android Studio project import or Gradle daemon is required.
Use a fresh checkout for a release. Downloaded archives are checked
against sources.lock. Treat extracted sources and all build caches as trusted
local files. To refresh them, start with an empty build directory.
Set JOBS to limit the number of parallel native build jobs.

```sh
scripts/fetch
OFFLINE=1 scripts/test
OFFLINE=1 scripts/build
```

Without a signing directory this produces build/unsigned.apk. Host tests use
the host JDK and system OpenSSL. The release uses pinned Android libcrypto.
Loopback exceptions in tests are excluded from Android builds.

## Sign and install

Use a private directory outside the repository. Run new-key once per
signing identity. Keep both generated files in a secure backup and protect
the computer account. Losing them prevents in-place updates. The local
password file is readable by its owner. Never commit or attach either file.

```sh
export LUMA_KEYS="$HOME/.local/share/velacast-lite-release"
scripts/new-key
scripts/build
scripts/verify
adb devices
scripts/install SERIAL
```

The last command installs and opens the app on the specified authorized
target. Check the pairing prompt on the TV and disable debugging afterwards.
The release APK is build/VelaCast-Lite.apk. The package remains dev.lumacast.tv to allow updates signed with the original key.
Use a distinct application ID for independently signed variants if desired.

## Checks and limitations

- scripts/test builds the actual native core and Kotlin JNI entry points for
  the host. It checks lifecycle, TXT fields, local discovery metadata, RTSP
  OPTIONS and info, PIN callback, survival after rejecting a disallowed peer,
  refusal of SETUP, legacy `/pair-setup`, `/fp-setup`, `RECORD` and HTTP
  before pairing (including after a PIN is displayed), and rejection of an
  unpaired key in `pair-verify`. It also checks timing and Annex B
  configuration parsing. A separate C test covers private prefixes, sender
  selection, pairing message limits, invalid interfaces and native
  destination controls.
- scripts/verify checks the signed artifact, permissions, TV entry point,
  minimum SDK, library list, 16 KiB alignment, non-executable stack,
  RELRO, immediate symbol binding and expected JNI exports. It looks for
  accidental private keys and home paths. This is a limited static check.
- On a real TV, test a new pairing, cancellation, timeout, suspension on Home,
  a rejected second sender, network switching and reconnection. Play a personal
  video with speech, rotate at least ten times and check audio drift over
  20 minutes. Confirm no frozen image, stripes, aspect distortion or old
  frames after reconnecting. Test with the TV denied WAN at the router.
  Use counters or metadata alone, without collecting private content.
- Record the TV OS and codec capabilities alongside the results. Avoid
  claiming hardware compatibility or promoting a stable release before testing.

## Rotation test on Android TV

Use a personal video and switch between portrait and landscape during playback.
To check the active format on an authorized TV, run the following command.
The last decoder state is available in memory until a new session or app restart.

```sh
adb -s SERIAL shell dumpsys activity dev.lumacast.tv/.MainActivity | grep VelaVideo
```

The counters in, fed and out count received access units, submitted packets and
video outputs released to the surface. They exclude screen content.
Check that the resolution follows the phone and that the connection stays
active. The host test also exercises a slow decoder, a full queue, rapid
changes in orientation and recovery from an AVC or HEVC key picture.

## Publish from a clean Git checkout

1. Review git status, git ls-files and the author metadata. Choose an empty
   GitHub repository. Do not initialize a second README or license there.
2. Push the main branch to the intended repository and tag the exact tested
   commit. Enable private security reports. The project does not push, tag
   or publish automatically.
3. With LUMA_KEYS configured, run scripts/release. Compare the certificate
   SHA-256 printed by scripts/verify with the expected signer.
4. For this build use a GitHub **pre-release**. Attach the APK, matching
   source.tar.gz, github.zip and SHA256SUMS from dist. Include the signer
   fingerprint and test status. Keep corresponding sources accessible with
   each distributed binary as described in [GPLv3 section 6](https://www.gnu.org/licenses/gpl-3.0.en.html#section6).

The github.zip archive is the public project tree. The larger source archive
also contains the four locked native source archives and the Kotlin
standard-library sources. Obtain the Kotlin compiler ZIP specified in
sources.lock with scripts/fetch or supply it in build/downloads/kotlin.zip
before using OFFLINE=1. The SDK and JDK are separate build tools.
