set -euo pipefail
export LC_ALL=C.UTF-8
export SOURCE_DATE_EPOCH=1782864000
ROOT=$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)
cd "$ROOT"
B="$ROOT/build"
D="$B/vendor"
: "${ANDROID_HOME:?Set ANDROID_HOME first}"
export ANDROID_NDK_ROOT="$ANDROID_HOME/ndk/27.0.12077973"
LLVM="$ANDROID_NDK_ROOT/toolchains/llvm/prebuilt/linux-x86_64"
TOOLS="$ANDROID_HOME/build-tools/35.0.0"
SDK="$ANDROID_HOME/platforms/android-35/android.jar"
export PATH="$ANDROID_HOME/cmake/3.22.1/bin:$LLVM/bin:$TOOLS:$PATH"
