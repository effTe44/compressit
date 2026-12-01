#!/usr/bin/env bash
# Compile pour le PC (Linux x86_64) un FFmpeg d'analyse avec libvmaf et dav1d,
# pour mesurer la qualité (VMAF) des vidéos compressées par le téléphone.
#
# Usage : native/build-host-vmaf.sh
# Résultat : native/out/host/bin/ffmpeg (décodage + filtres libvmaf/ssim/psnr ; pas d'encodeurs vidéo)
#
# Sans nasm, les optimisations x86 sont désactivées : plus lent, mais suffisant pour l'analyse.
# Meson n'est pas installé sur le système : il est téléchargé et exécuté depuis ses sources.

set -euo pipefail
export LC_ALL=C

NATIVE_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
PROJECT_DIR="$(dirname "$NATIVE_DIR")"
# shellcheck source=versions.sh
source "$NATIVE_DIR/versions.sh"

MESON_VERSION=1.12.1
MESON_URL="https://github.com/mesonbuild/meson/releases/download/${MESON_VERSION}/meson-${MESON_VERSION}.tar.gz"
VMAF_VERSION=3.2.1
VMAF_URL="https://github.com/Netflix/vmaf/archive/refs/tags/v${VMAF_VERSION}.tar.gz"
DAV1D_VERSION=1.5.5
DAV1D_URL="https://code.videolan.org/videolan/dav1d/-/archive/${DAV1D_VERSION}/dav1d-${DAV1D_VERSION}.tar.gz"

if [[ -z "${ANDROID_HOME:-}" && -f "$PROJECT_DIR/local.properties" ]]; then
    ANDROID_HOME="$(sed -n 's/^sdk\.dir=//p' "$PROJECT_DIR/local.properties")"
fi
export PATH="$ANDROID_HOME/cmake/$CMAKE_VERSION/bin:$PATH"   # ninja

SRC_DIR="$NATIVE_DIR/sources"
BUILD_DIR="$NATIVE_DIR/build/host"
PREFIX="$NATIVE_DIR/out/host"
JOBS="$(nproc)"
export PKG_CONFIG_LIBDIR="$PREFIX/lib/pkgconfig:$PREFIX/lib/x86_64-linux-gnu/pkgconfig"
export PKG_CONFIG_PATH=""

log() { printf '\n\033[1;34m==> %s\033[0m\n' "$*"; }

fetch() {  # fetch <nom> <url> : télécharge (une fois) et extrait dans sources/<nom>
    local name="$1" url="$2" archive
    archive="$SRC_DIR/archives/${name}-$(basename "$url")"
    mkdir -p "$SRC_DIR/archives"
    [[ -f "$archive" ]] || { log "Téléchargement de $name"; curl -fL --retry 3 -o "$archive.part" "$url"; mv "$archive.part" "$archive"; }
    echo "$name : sha256 $(sha256sum "$archive" | cut -d' ' -f1)"
    if [[ ! -d "$SRC_DIR/$name" ]]; then
        local tmp="$SRC_DIR/.extract-$name"
        rm -rf "$tmp"; mkdir -p "$tmp"; tar -xf "$archive" -C "$tmp"
        mv "$tmp"/* "$SRC_DIR/$name"; rmdir "$tmp"
    fi
}

fetch meson "$MESON_URL"
MESON=(python3 "$SRC_DIR/meson/meson.py")
MESON_ARGS=(--prefix="$PREFIX" --libdir=lib --buildtype=release --default-library=static)

log "libvmaf $VMAF_VERSION"
fetch vmaf "$VMAF_URL"
"${MESON[@]}" setup --reconfigure "$BUILD_DIR/vmaf" "$SRC_DIR/vmaf/libvmaf" "${MESON_ARGS[@]}" \
    -Denable_tests=false -Denable_docs=false -Denable_asm=false -Dbuilt_in_models=true \
    -Denable_float=true
ninja -C "$BUILD_DIR/vmaf" -j "$JOBS" install

log "dav1d $DAV1D_VERSION"
fetch dav1d "$DAV1D_URL"
"${MESON[@]}" setup --reconfigure "$BUILD_DIR/dav1d" "$SRC_DIR/dav1d" "${MESON_ARGS[@]}" \
    -Denable_tools=false -Denable_tests=false -Denable_asm=false
ninja -C "$BUILD_DIR/dav1d" -j "$JOBS" install

log "FFmpeg $FFMPEG_VERSION (hôte, analyse)"
[[ -d "$SRC_DIR/ffmpeg" ]] || { echo "Sources FFmpeg absentes : lancer d'abord native/build-ffmpeg.sh" >&2; exit 1; }
mkdir -p "$BUILD_DIR/ffmpeg"
(
    cd "$BUILD_DIR/ffmpeg"
    "$SRC_DIR/ffmpeg/configure" --prefix="$PREFIX" \
        --pkg-config-flags=--static --extra-libs="-lstdc++ -lm -lpthread" \
        --disable-x86asm --disable-doc --disable-debug --disable-ffplay \
        --disable-autodetect --enable-zlib \
        --enable-libvmaf --enable-libdav1d --disable-network
    make -j "$JOBS"
    make install
)
"$PREFIX/bin/ffmpeg" -hide_banner -filters | grep -q libvmaf && log "OK : $PREFIX/bin/ffmpeg (libvmaf disponible)"
