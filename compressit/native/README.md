# native/ : FFmpeg et encodeurs pour Android

Compilation de **FFmpeg** avec **SVT-AV1** (AV1), **x265** (HEVC) et **Opus** pour `arm64-v8a`, Android 13+ (API 33).
La configuration est **GPL** à cause de x265. Les sources sont téléchargées à la compilation et vérifiées par SHA-256.

| Fichier | Rôle |
|---|---|
| `versions.sh` | Versions et SHA-256 des sources, versions du NDK et de CMake |
| `build-ffmpeg.sh` | Télécharge, compile et installe dans `out/arm64-v8a/` |
| `bench/bench-device.sh` | Mesures sur téléphone via adb (temps, vitesse, taille par encodeur et preset) |
| `build-host-vmaf.sh` | FFmpeg d'analyse pour le PC (libvmaf + dav1d) → `out/host/bin/ffmpeg` |

## Prérequis

- SDK Android : chemin dans `$ANDROID_HOME`, sinon dans `sdk.dir` de `local.properties`.
- Paquets SDK : `android sdk install ndk/29.0.14206865 cmake/3.31.6`. CMake inclut ninja.
- Outils de l'hôte : `bash`, `make`, `curl`, `tar`, `pkg-config`, `perl` (pour `configure`). nasm n'est pas nécessaire, car on ne compile que pour arm64.

## Compiler

```sh
native/build-ffmpeg.sh          # tout : opus, svtav1, x265, ffmpeg (~5 min sur 8 cœurs)
native/build-ffmpeg.sh ffmpeg   # une seule étape
native/build-ffmpeg.sh clean    # supprime build/ et out/ (garde les sources téléchargées)
```

Résultat dans `out/arm64-v8a/` :
- `lib/*.a` et `include/` : bibliothèques statiques (libavcodec, libavformat… et les codecs) ;
- `bin/ffmpeg`, `bin/ffprobe` : exécutables autonomes (~28 Mo chacun, avec tous les composants FFmpeg ; à réduire plus tard).

Encodeurs utiles activés : `libsvtav1`, `libx265`, `libopus`, `aac`, `h264_mediacodec`, `hevc_mediacodec` (matériels).

## Utilisation par l'application

L'exécutable `out/arm64-v8a/bin/ffmpeg` est copié par Gradle dans l'APK sous le nom
`lib/arm64-v8a/libffmpeg.so`, via la tâche `copyFfmpeg<Variant>` d'`app/build.gradle.kts`.
**Il faut donc lancer `native/build-ffmpeg.sh` avant le premier build de l'application.**
L'app le lance dans un processus séparé (`app/src/main/cpp/process_spawn.c`).

## Particularités du build

- **Alignement 16 Ko** (`-Wl,-z,max-page-size=16384`), exigé par Google Play pour Android 15+.
- **libc++ liée statiquement** (`-static-libstdc++`) : pas de `libc++_shared.so` à embarquer. Les seules dépendances dynamiques sont des bibliothèques système : libc, libm, libdl, libz, libandroid, libmediandk.
- **Trois correctifs appliqués à x265**, automatiquement dans le script :
  1. Ses fichiers assembleur `.S` sont compilés par une commande personnalisée qui oublie la cible Android. On l'ajoute avec `X265_ASM_TARGET_ARGS`.
  2. Sa détection des extensions CPU à l'exécution (`getauxval`) est désactivée par CMake pour `CMAKE_SYSTEM_NAME=Android`. Elle est réactivée, sinon seuls les noyaux NEON de base sont compilés.
  3. Le fichier `x265.pc` généré est invalide sous Android. Son champ `Libs.private` est réécrit.
- `--disable-autodetect` : rien n'est détecté depuis la machine hôte. Tout est activé explicitement.

## Mesures sur téléphone

```sh
# Filmer quelques vidéos avec l'appareil photo, puis :
native/bench/bench-device.sh /sdcard/DCIM/Camera/20261201_120000.mp4
CONFIGS="av1_p10 hevc_hw" PULL=1 native/bench/bench-device.sh /sdcard/DCIM/Camera/*.mp4
```

Le script copie `ffmpeg` dans `/data/local/tmp/compressit/` et encode chaque vidéo avec chaque configuration. Il écrit `bench/results/<date>/results.csv` : taille, gain, temps, vitesse par rapport au temps réel, état thermique.

## Licence

L'ensemble (FFmpeg `--enable-gpl` + x265) est sous **GPL**. L'application doit donc être distribuée sous GPL v3, avec son code source. **Ne jamais ajouter `libfdk_aac`**, dont la licence est incompatible avec la GPL.
