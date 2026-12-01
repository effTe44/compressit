#!/usr/bin/env bash
# Compile FFmpeg + SVT-AV1 + x265 + Opus + dav1d pour Android arm64-v8a (GPL).
#
# Usage : native/build-ffmpeg.sh [all|opus|svtav1|x265|dav1d|ffmpeg|clean]
#
# Prérequis : SDK Android avec le NDK et CMake (versions dans versions.sh).
# Le SDK est trouvé via $ANDROID_HOME, sinon via sdk.dir de local.properties.
#
# Produit dans native/out/arm64-v8a/ :
#   include/, lib/*.a   bibliothèques statiques (FFmpeg + codecs)
#   bin/ffmpeg, ffprobe exécutables autonomes (utiles pour les mesures via adb)

set -euo pipefail

NATIVE_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
PROJECT_DIR="$(dirname "$NATIVE_DIR")"
# shellcheck source=versions.sh
source "$NATIVE_DIR/versions.sh"

# --- Localisation du SDK / NDK / CMake --------------------------------------
if [[ -z "${ANDROID_HOME:-}" && -f "$PROJECT_DIR/local.properties" ]]; then
    ANDROID_HOME="$(sed -n 's/^sdk\.dir=//p' "$PROJECT_DIR/local.properties")"
fi
: "${ANDROID_HOME:?ANDROID_HOME introuvable (ni variable, ni local.properties)}"
NDK="${ANDROID_NDK_HOME:-$ANDROID_HOME/ndk/$NDK_VERSION}"
CMAKE_BIN="$ANDROID_HOME/cmake/$CMAKE_VERSION/bin"
[[ -d "$NDK" ]] || { echo "NDK absent : $NDK" >&2; exit 1; }
[[ -x "$CMAKE_BIN/cmake" ]] || { echo "CMake absent : $CMAKE_BIN" >&2; exit 1; }
export PATH="$CMAKE_BIN:$PATH"   # cmake + ninja

TOOLCHAIN="$NDK/toolchains/llvm/prebuilt/linux-x86_64"
SYSROOT="$TOOLCHAIN/sysroot"
TARGET="aarch64-linux-android"
CC="$TOOLCHAIN/bin/${TARGET}${ANDROID_API}-clang"
CXX="$TOOLCHAIN/bin/${TARGET}${ANDROID_API}-clang++"

SRC_DIR="$NATIVE_DIR/sources"
BUILD_DIR="$NATIVE_DIR/build/$ABI"
PREFIX="$NATIVE_DIR/out/$ABI"
JOBS="${JOBS:-$(nproc)}"  # surcharger avec JOBS=4 si la RAM manque

# Alignement 16 Ko (obligatoire sur Google Play pour Android 15+ ; défaut du NDK r28+).
LDFLAGS_COMMON="-Wl,-z,max-page-size=16384"
CFLAGS_COMMON="-O3 -fPIC"

export PKG_CONFIG_LIBDIR="$PREFIX/lib/pkgconfig"
export PKG_CONFIG_PATH=""

CMAKE_ANDROID_ARGS=(
    -G Ninja
    -DCMAKE_TOOLCHAIN_FILE="$NDK/build/cmake/android.toolchain.cmake"
    -DANDROID_ABI="$ABI"
    -DANDROID_PLATFORM="android-$ANDROID_API"
    -DCMAKE_BUILD_TYPE=Release
    -DCMAKE_INSTALL_PREFIX="$PREFIX"
    -DCMAKE_INSTALL_LIBDIR=lib
    -DCMAKE_POSITION_INDEPENDENT_CODE=ON
    -DBUILD_SHARED_LIBS=OFF
)

log() { printf '\n\033[1;34m==> %s\033[0m\n' "$*"; }

# fetch <nom> <url> <sha256 attendu ou vide> : télécharge et extrait dans sources/<nom>
fetch() {
    local name="$1" url="$2" sha="$3"
    local archive="$SRC_DIR/archives/$(basename "$url")"
    mkdir -p "$SRC_DIR/archives"
    if [[ ! -f "$archive" ]]; then
        log "Téléchargement de $name"
        curl -fL --retry 3 -o "$archive.part" "$url"
        mv "$archive.part" "$archive"
    fi
    local actual
    actual="$(sha256sum "$archive" | cut -d' ' -f1)"
    if [[ -z "$sha" ]]; then
        echo "ATTENTION : pas de SHA-256 de référence pour $name ; calculé : $actual" >&2
    elif [[ "$actual" != "$sha" ]]; then
        echo "ERREUR : SHA-256 incorrect pour $archive" >&2
        echo "  attendu : $sha" >&2
        echo "  obtenu  : $actual" >&2
        exit 1
    fi
    if [[ ! -d "$SRC_DIR/$name" ]]; then
        local tmp="$SRC_DIR/.extract-$name"
        rm -rf "$tmp"; mkdir -p "$tmp"
        tar -xf "$archive" -C "$tmp"
        mv "$tmp"/* "$SRC_DIR/$name"
        rmdir "$tmp"
    fi
}

build_opus() {
    fetch opus "$OPUS_URL" "$OPUS_SHA256"
    log "Compilation d'Opus $OPUS_VERSION"
    cmake -S "$SRC_DIR/opus" -B "$BUILD_DIR/opus" "${CMAKE_ANDROID_ARGS[@]}" \
        -DOPUS_BUILD_PROGRAMS=OFF -DOPUS_BUILD_TESTING=OFF -DOPUS_BUILD_SHARED_LIBRARY=OFF \
        -DOPUS_INSTALL_PKG_CONFIG_MODULE=ON -DOPUS_INSTALL_CMAKE_CONFIG_MODULE=OFF
    cmake --build "$BUILD_DIR/opus" -j "$JOBS"
    cmake --install "$BUILD_DIR/opus"
}

build_svtav1() {
    fetch svtav1 "$SVTAV1_URL" "$SVTAV1_SHA256"
    log "Compilation de SVT-AV1 $SVTAV1_VERSION"
    cmake -S "$SRC_DIR/svtav1" -B "$BUILD_DIR/svtav1" "${CMAKE_ANDROID_ARGS[@]}" \
        -DBUILD_APPS=OFF -DBUILD_TESTING=OFF -DBUILD_DEC=OFF
    cmake --build "$BUILD_DIR/svtav1" -j "$JOBS"
    cmake --install "$BUILD_DIR/svtav1"
}

build_x265() {
    fetch x265 "$X265_URL" "$X265_SHA256"
    log "Compilation de x265 $X265_VERSION (8 bits)"
    # x265 compile ses .S via une commande personnalisée qui appelle clang++ sans
    # la cible Android (donc pour x86_64) : on ajoute la cible à ARM_ARGS.
    sed -i 's/^\(\s*\)set(ARM_ARGS -O3)$/\1set(ARM_ARGS -O3 ${X265_ASM_TARGET_ARGS})/' \
        "$SRC_DIR/x265/source/CMakeLists.txt"
    grep -q 'X265_ASM_TARGET_ARGS' "$SRC_DIR/x265/source/CMakeLists.txt" \
        || { echo "Patch x265 (ARM_ARGS) non appliqué" >&2; exit 1; }
    # La détection des extensions CPU à l'exécution (getauxval, dotprod/i8mm/SVE2) marche
    # sous Android (__linux__ est défini) mais CMake la désactive pour CMAKE_SYSTEM_NAME=Android.
    # Sans elle, seuls les noyaux NEON de base sont compilés.
    sed -i 's/MATCHES "Linux|Darwin|Windows")/MATCHES "Linux|Android|Darwin|Windows")/' \
        "$SRC_DIR/x265/source/CMakeLists.txt"
    grep -q 'Linux|Android|Darwin|Windows' "$SRC_DIR/x265/source/CMakeLists.txt" \
        || { echo "Patch x265 (détection CPU) non appliqué" >&2; exit 1; }
    cmake -S "$SRC_DIR/x265/source" -B "$BUILD_DIR/x265" "${CMAKE_ANDROID_ARGS[@]}" \
        -DENABLE_SHARED=OFF -DENABLE_CLI=OFF -DENABLE_PIC=ON \
        -DENABLE_LIBNUMA=OFF -DENABLE_ASSEMBLY=ON \
        -DX265_ASM_TARGET_ARGS="--target=${TARGET}${ANDROID_API}"
    cmake --build "$BUILD_DIR/x265" -j "$JOBS"
    cmake --install "$BUILD_DIR/x265"
    # Le .pc généré pour Android est invalide (« -l-l:libunwind.a », -lc++ partagée) :
    # on impose libc++ statique (pas de libc++_shared.so à embarquer).
    sed -i -E 's/^Libs\.private:.*/Libs.private: -lc++_static -lc++abi -lm -ldl/' \
        "$PREFIX/lib/pkgconfig/x265.pc"
}

build_dav1d() {
    fetch meson "$MESON_URL" "$MESON_SHA256"
    fetch dav1d "$DAV1D_URL" "$DAV1D_SHA256"
    log "Compilation de dav1d $DAV1D_VERSION"
    local cross="$BUILD_DIR/android-cross.ini"
    mkdir -p "$BUILD_DIR"
    cat > "$cross" <<CROSS
[binaries]
c = '$CC'
cpp = '$CXX'
ar = '$TOOLCHAIN/bin/llvm-ar'
strip = '$TOOLCHAIN/bin/llvm-strip'
pkg-config = 'pkg-config'

[host_machine]
system = 'android'
cpu_family = 'aarch64'
cpu = 'armv8-a'
endian = 'little'

[built-in options]
c_args = ['-O3', '-fPIC']
c_link_args = ['$LDFLAGS_COMMON']
CROSS
    python3 "$SRC_DIR/meson/meson.py" setup --reconfigure "$BUILD_DIR/dav1d" "$SRC_DIR/dav1d" \
        --cross-file "$cross" --prefix="$PREFIX" --libdir=lib --buildtype=release \
        --default-library=static -Denable_tools=false -Denable_tests=false -Denable_asm=true
    ninja -C "$BUILD_DIR/dav1d" -j "$JOBS" install
    # Android : pthread et dl sont dans libc (pas de libpthread séparée).
    sed -i -E 's/ -l(pthread|rt)\b//g; s/ -pthread\b//g' "$PREFIX/lib/pkgconfig/dav1d.pc"
}

build_ffmpeg() {
    fetch ffmpeg "$FFMPEG_URL" "$FFMPEG_SHA256"
    log "Configuration de FFmpeg $FFMPEG_VERSION"
    mkdir -p "$BUILD_DIR/ffmpeg"
    (
        cd "$BUILD_DIR/ffmpeg"
        "$SRC_DIR/ffmpeg/configure" \
            --prefix="$PREFIX" \
            --target-os=android --arch=aarch64 --cpu=armv8-a --enable-cross-compile \
            --cc="$CC" --cxx="$CXX" --ld="$CXX" \
            --nm="$TOOLCHAIN/bin/llvm-nm" --ar="$TOOLCHAIN/bin/llvm-ar" \
            --ranlib="$TOOLCHAIN/bin/llvm-ranlib" --strip="$TOOLCHAIN/bin/llvm-strip" \
            --sysroot="$SYSROOT" \
            --pkg-config=pkg-config --pkg-config-flags=--static \
            --extra-cflags="$CFLAGS_COMMON -I$PREFIX/include" \
            --extra-ldflags="$LDFLAGS_COMMON -L$PREFIX/lib -static-libstdc++" \
            --enable-gpl \
            --enable-static --disable-shared --enable-pic \
            --disable-doc --disable-debug --disable-ffplay \
            --disable-autodetect --enable-zlib \
            --enable-jni --enable-mediacodec \
            --enable-libsvtav1 --enable-libx265 --enable-libopus --enable-libdav1d \
            --disable-network --disable-devices
        log "Compilation de FFmpeg"
        make -j "$JOBS"
        make install
    )
    "$TOOLCHAIN/bin/llvm-strip" "$PREFIX/bin/ffmpeg" "$PREFIX/bin/ffprobe"
}

case "${1:-all}" in
    opus)   build_opus ;;
    svtav1) build_svtav1 ;;
    dav1d)  build_dav1d ;;
    x265)   build_x265 ;;
    ffmpeg) build_ffmpeg ;;
    all)    build_opus; build_svtav1; build_x265; build_dav1d; build_ffmpeg ;;
    clean)  rm -rf "$NATIVE_DIR/build" "$NATIVE_DIR/out" ;;
    *)      echo "Usage : $0 [all|opus|svtav1|x265|dav1d|ffmpeg|clean]" >&2; exit 2 ;;
esac

log "Terminé : $PREFIX"
