# CompressIt : journal d'avancement

Ce dossier (`compressit-docs/`) regroupe les études, les décisions et le suivi du projet. Le code est dans `../compressit/`.

| Document | Contenu |
|---|---|
| [ETUDE_TECHNIQUE.md](ETUDE_TECHNIQUE.md) | Choix des outils (FFmpeg + SVT-AV1/x265/Opus), estimation de la taille, architecture, prototype |
| AVANCEMENT.md (ce fichier) | Journal daté, état de l'environnement, prochaines étapes |

---

## 2026-12-01 : étude et vérification de l'environnement

### Fait
- Étude technique rédigée et décisions prises (voir §0 de l'étude) : open source GPL v3, AV1 + Opus par défaut, un seul moteur FFmpeg en v1, test sur Galaxy S23, HDR hors périmètre, « Ouvrir avec / Partager vers ».
- Projet Android initialisé par l'utilisateur dans `compressit/` :
  - package `fr.floriant4.compressit`, Kotlin, Compose ;
  - AGP 9.5.3, Gradle 9.6.0, Kotlin 2.2.10 ;
  - compileSdk et targetSdk 37, **minSdk 33**.

### État de l'environnement de développement

| Élément | État | Remarque |
|---|---|---|
| SDK Android (`~/Android/Sdk`) | ✅ | platforms 36 à 37.1, build-tools 36.0, 36.1 et 37.0, platform-tools (adb) |
| `android` CLI | ✅ | 1.1 |
| JDK | ✅ | OpenJDK 25 (+ toolchain Gradle 25 via foojay) |
| git, make, gcc, pkg-config, python3, curl, perl | ✅ | |
| **NDK** | ❌ **manquant** | À installer : NDK r29 ou r30 (alignement 16 Ko par défaut depuis r28) |
| **CMake + Ninja** | ❌ **manquant** | À installer : paquet SDK `cmake/3.31.6`, qui inclut ninja. On évite CMake 4.x, qui refuse certains vieux `CMakeLists` (x265). |
| meson | ❌ absent | Seulement nécessaire pour dav1d (décodeur AV1), dont on n'a pas besoin en v1 |
| nasm / yasm | ➖ inutile | Il ne sert que pour x86 ; on cible arm64 uniquement |
| **Galaxy S23 branché** | ❌ aucun appareil | Activer le débogage USB et le brancher pour le prototype |
| Build du projet de base | ✅ | `./gradlew assembleDebug` réussit et produit `app-debug.apk` (29 Mo en debug) |

### Environnement déplacé sur le disque de données (même jour)
- SDK Android : `~/Android/Sdk` → **`/mnt/dataext4/tools/android/sdk`**.
- Cache Gradle : `~/.gradle` → **`/mnt/dataext4/tools/gradle`** (12 Go).
- `~/.profile` : ajout de `ANDROID_HOME`, `GRADLE_USER_HOME` et de `platform-tools` dans le `PATH`.
- `compressit/local.properties` : `sdk.dir=/mnt/dataext4/tools/android/sdk`.
- Installés : **NDK 29.0.14206865**, **CMake 3.31.6** (avec ninja 1.12.1).
- Le build de l'application fonctionne avec les nouveaux chemins.
- ⚠️ **Reste à faire par l'utilisateur** :
  - dans Android Studio, régler *Android SDK Location* et *Gradle user home* sur les nouveaux chemins ;
  - se reconnecter, pour que `~/.profile` soit pris en compte.

### Compilation de FFmpeg (`compressit/native/`)
- Le script `native/build-ffmpeg.sh` compile pour arm64-v8a, API 33 :

  | Composant | Version | Vérification de l'archive |
  |---|---|---|
  | FFmpeg | 9.1 | signature GPG vérifiée |
  | SVT-AV1 | 4.3.0 | SHA-256 enregistré au premier téléchargement |
  | x265 | 4.2 | SHA-256 enregistré au premier téléchargement |
  | Opus | 1.6.1 | SHA-256 conforme au fichier officiel |
- Encodeurs disponibles : `libsvtav1`, `libx265`, `libopus`, `aac`, `h264_mediacodec`, `hevc_mediacodec`.
- Alignement 16 Ko vérifié. libc++ est liée statiquement. Les seules dépendances sont des bibliothèques système.
- Deux problèmes de compilation de x265 corrigés dans le script : la cible Android manquait pour les fichiers assembleur, et le fichier `x265.pc` était invalide. Détails dans `native/README.md`.
- Résultat : `ffmpeg` et `ffprobe` autonomes (~28 Mo chacun, avec tous les composants FFmpeg), plus les bibliothèques statiques.
- Script de mesures `native/bench/bench-device.sh`. Il lance FFmpeg sur le téléphone via adb et compare 8 configurations : SVT-AV1 presets 8, 10 et 12 ; AV1 en 720p ; x265 fast et medium ; HEVC matériel ; décodage matériel. Il produit un CSV avec la taille, le gain, la vitesse et l'état thermique. Les filtres de redimensionnement et de fps ont été validés en portrait et en paysage.
- Recompilation complète depuis zéro vérifiée : **3 min 43 s** sur 8 cœurs, tous les SHA-256 vérifiés.
- FFmpeg 9.1 inclut les protocoles `fd:` et `android_content` (lecture directe des URI `content://`). Ils serviront pour « Ouvrir avec ».
- ❗ **Pas encore testé sur un appareil** : le S23 n'est pas branché.

### Prochaines étapes
1. **Brancher le S23** (débogage USB), filmer 2 ou 3 vidéos de test et lancer `native/bench/bench-device.sh`.
2. Analyser les mesures et fixer les préréglages. Calculer le VMAF sur PC à partir des sorties récupérées avec `PULL=1`.
3. Choisir le mode d'intégration de FFmpeg dans l'application. Piste privilégiée : livrer l'**exécutable** `ffmpeg` sous forme de `libffmpeg.so` dans `jniLibs`, lancé dans un processus séparé. Avantages :
   - une erreur dans FFmpeg ne fait pas planter l'application ;
   - pas d'état global à réinitialiser entre deux compressions ;
   - c'est le même binaire que celui des mesures ;
   - la progression se lit avec `-progress`.

   L'autre possibilité est d'intégrer `fftools` en bibliothèque JNI. Elle sera étudiée dans un document séparé.
4. Réduire la taille du binaire (`--disable-everything` puis activer seulement les composants utiles).

### Dépôt git
- Dépôt initialisé à la racine (`/mnt/dataext4/projects/compressit`, branche `main`), avec le code et la documentation.
- Licence **GPL v3** (`LICENSE`).
- Commit initial `f52a49d`. Pas encore de dépôt distant.
