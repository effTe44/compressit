# Versions des dépendances natives (sourcé par build-ffmpeg.sh).
# Les SHA-256 sont vérifiés après téléchargement ; les mettre à jour en même temps que les versions.

NDK_VERSION=29.0.14206865
CMAKE_VERSION=3.31.6
ANDROID_API=33
ABI=arm64-v8a

FFMPEG_VERSION=9.1
FFMPEG_URL="https://ffmpeg.org/releases/ffmpeg-${FFMPEG_VERSION}.tar.xz"
FFMPEG_SHA256="1a4d394ae63d190a526cd052eb4415c156b5c5e2df37efab41a7de0b8fde2433"  # signature GPG vérifiée

SVTAV1_VERSION=4.3.0
SVTAV1_URL="https://gitlab.com/AOMediaCodec/SVT-AV1/-/archive/v${SVTAV1_VERSION}/SVT-AV1-v${SVTAV1_VERSION}.tar.gz"
SVTAV1_SHA256="95ce8fc2381ba707e65ac8b9b2e165915bfbe9cd4d2f7b0f58d64ce31bd98f6d"  # archive GitLab (premier téléchargement)

X265_VERSION=4.2
X265_URL="https://bitbucket.org/multicoreware/x265_git/downloads/x265_${X265_VERSION}.tar.gz"
X265_SHA256="40b1ea0453e0309f0eba934e0ddf533f8f6295966679e8894e8f1c1c8d5e1210"  # premier téléchargement

OPUS_VERSION=1.6.1
OPUS_URL="https://downloads.xiph.org/releases/opus/opus-${OPUS_VERSION}.tar.gz"
OPUS_SHA256="6ffcb593207be92584df15b32466ed64bbec99109f007c82205f0194572411a1"  # = SHA256SUMS.txt officiel

# Décodeur AV1 (sources AV1, y compris les vidéos produites par l'app) ; compilé avec Meson.
DAV1D_VERSION=1.5.5
DAV1D_URL="https://code.videolan.org/videolan/dav1d/-/archive/${DAV1D_VERSION}/dav1d-${DAV1D_VERSION}.tar.gz"
DAV1D_SHA256="76ad07ab121d68407b64a6f50f540c90ca0b066d178bdc9adbea14acf4ce25a9"  # premier téléchargement

# Meson (outil de compilation de dav1d), exécuté depuis ses sources (pur Python).
MESON_VERSION=1.12.1
MESON_URL="https://github.com/mesonbuild/meson/releases/download/${MESON_VERSION}/meson-${MESON_VERSION}.tar.gz"
MESON_SHA256="ab0a6ca09f8ef70c564c8241fb5a23957886a0b53fb58412b5e07eaf07dba743"  # premier téléchargement
