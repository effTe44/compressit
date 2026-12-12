<p align="center">
  <img src=".github/icon.svg" width="128" height="128" alt="CompressIt icon">
</p>

<h1 align="center">CompressIt</h1>

<p align="center">
  Lighter videos, compressed right on your phone.
</p>

<p align="center">
  <a href="https://github.com/effTe44/compressit/releases/latest"><b>⬇ Download the latest APK</b></a>
</p>

---

CompressIt is an Android app that shrinks the videos you film so they are easier to share and take less space. It uses modern codecs (**AV1** and **HEVC**) and runs entirely on the device: nothing is uploaded, and the original video is never modified.

> The interface is currently in French.

## Requirements

- Android 13 or later
- A 64-bit ARM phone (`arm64-v8a`): nearly every recent phone

## Install

1. Download the `.apk` file from the [latest release](https://github.com/effTe44/compressit/releases/latest).
2. Open it on your phone and allow installation from this source when Android asks.

## How it works

1. **Pick a video** with the system photo picker. No storage permission is needed.
2. **Choose a preset:**

   | Preset | Codec | Best for |
   |---|---|---|
   | Balanced | AV1 (SVT-AV1, software) | Good quality, much smaller files |
   | Smallest | AV1 (SVT-AV1, software) | Maximum reduction, mono audio |
   | Compatible | HEVC (x265, software) | Files that play almost anywhere |
   | Fast | HEVC (phone's hardware encoder) | Speed, at the cost of a larger file |

3. **Choose a maximum resolution:** 1080p, 720p, 480p or 360p. Videos are never upscaled, and the frame rate is capped at 30 fps. Audio is re-encoded to AAC.
4. **Compress.** The progress screen shows the progress, the encoding speed, the time left and the current output size. Compression keeps running in the background and with the screen off, with progress shown in a notification. It can be cancelled at any time.
5. **Get the result.** The compressed copy is saved to `Movies/CompressIt` as `<name>_compressit.mp4`. The app shows how much space was saved, and you can open or share the file directly.

### Under the hood

The app bundles its own build of [FFmpeg](https://ffmpeg.org/) with SVT-AV1, x265, dav1d and Opus, cross-compiled for Android by [`native/build-ffmpeg.sh`](compressit/native/build-ffmpeg.sh). FFmpeg runs as a separate process, and the hardware encoder is used through Android's MediaCodec. The UI is built with Jetpack Compose and Material 3 Expressive.

## Building from source

The Android project lives in [`compressit/`](compressit). You need the Android SDK with NDK `29.0.14206865` and CMake `3.31.6`.

```sh
cd compressit
native/build-ffmpeg.sh      # build FFmpeg and the codecs once (a few minutes)
./gradlew assembleDebug     # → app/build/outputs/apk/debug/app-debug.apk
```

See [`native/README.md`](compressit/native/README.md) for details on the native build. Every push is also built by [GitHub Actions](.github/workflows/apk.yml). Pushing a `v*` tag publishes a release with a signed APK.

## License

CompressIt is released under the [GNU GPL v3](LICENSE). It bundles FFmpeg built with x265, so the whole app is distributed under the GPL.
