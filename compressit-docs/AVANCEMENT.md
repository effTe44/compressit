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

### Compilation de l'APK sur GitHub
- Workflow `.github/workflows/apk.yml` (GitHub Actions, Ubuntu 24.04). Il se lance sur un push vers `main`, sur une pull request ou à la main (« Run workflow »).
  - Installe le NDK, CMake et la plateforme 37.1 aux versions de `native/versions.sh`.
  - Compile FFmpeg avec `native/build-ffmpeg.sh`. L'exécutable est **mis en cache** et n'est recompilé que si `versions.sh` ou `build-ffmpeg.sh` changent. `ANDROID_NDK_HOME` est vidé, car le runner le fait pointer vers un autre NDK.
  - Compile l'APK et le met dans les « Artifacts » du run.
- **Tag `v*`** (ex. `git tag v1.0 && git push origin v1.0`) : l'APK est aussi publié dans une **Release** GitHub.
- **Signature** : `app/build.gradle.kts` lit une signature release optionnelle dans les variables `COMPRESSIT_KEYSTORE`, `COMPRESSIT_KEYSTORE_PASSWORD`, `COMPRESSIT_KEY_ALIAS` et `COMPRESSIT_KEY_PASSWORD`. Dans GitHub, elle vient des secrets `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS` et `KEY_PASSWORD`. Sans ces secrets, le workflow produit un APK **debug**, signé avec une clé jetable différente à chaque run : il faut alors désinstaller l'app avant chaque mise à jour.
- Vérifié en local : `assembleRelease` avec une clé de test donne un APK signé (V2) de 16 Mo, qui contient `libffmpeg.so`.
- **README** en anglais à la racine du dépôt : icône (`.github/icon.svg`, tirée des drawables de l'icône adaptative), présentation, lien vers la dernière release, fonctionnement et compilation.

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

---

## 2026-12-01 (suite) : premières mesures sur le S23, VMAF sur PC, interface v0

### Mesures sur le Galaxy S23 (SM-S911B, Android 17), via adb
FFmpeg 9.1 fonctionne sur le téléphone. Vidéo de test : `Movies/brutofficiel_…mp4`, un clip de réseau social **déjà très compressé** (80 s, 720×1280, H.264 à 1,4 Mb/s, 13,8 Mo).

| Config | Taille | Gain | Temps |
|---|---|---|---|
| AV1 preset 8, CRF 35 | 10,9 Mo | −21 % | 56 s |
| **AV1 preset 10, CRF 35** | 10,6 Mo | −23 % | **16 s (5,2× le temps réel)** |
| AV1 preset 12, CRF 35 | 10,8 Mo | −22 % | 15 s |
| AV1 preset 10, CRF 42, Opus 32 kb/s mono | 6,5 Mo | −53 % | 16 s |
| x265 fast, CRF 28 | 8,5 Mo | −39 % | 166 s ⚠️ |
| x265 medium, CRF 28 | 8,7 Mo | −37 % | 82 s ⚠️ |
| HEVC matériel, 2,5 Mb/s fixe | 25,9 Mo | **+87 %** | 4 s (20×) |

⚠️ Les temps ne sont **pas fiables** : le téléphone était sur batterie (38 %) et passé en veille (`Dozing`) pendant les mesures, et Samsung bride alors fortement le processeur. Les tailles sont fiables.

Ce qu'on retient :
- **SVT-AV1 preset 10** est le bon réglage par défaut : aussi compact que le preset 8, mais bien plus rapide.
- Le −53 % ne vient **pas** d'une baisse de résolution (la source est déjà en 720p). Il vient d'un CRF plus élevé, donc d'une qualité plus basse. **À valider en VMAF.**
- L'**encodeur matériel à débit fixe grossit une vidéo déjà compressée**. Le préréglage « Rapide » calcule donc son débit à partir de celui de la source (environ 45 %, avec un plafond).
- On ne peut pas comparer AV1 et x265 sur la seule taille : leurs CRF ne donnent pas la même qualité.
- **Écran éteint, l'encodage est fortement ralenti.** L'app garde l'écran allumé pendant la compression ; un service de premier plan avec wake lock viendra ensuite, et il faudra le tester chez Samsung.
- Le Snapdragon 8 Gen 2 **n'expose pas SVE/SVE2**. SVT-AV1 utilise au mieux `neon_i8mm`, et x265 `NEON + DotProd + I8MM`.

Corrections faites pendant ces tests :
- **x265** : la détection des extensions CPU à l'exécution était désactivée par CMake sous Android, si bien que seul NEON de base était compilé. Corrigé dans `build-ffmpeg.sh`.
- **`bench-device.sh`** :
  - échappement des filtres pour le shell distant ;
  - CSV forcé en locale C, pour avoir des points décimaux ;
  - décodeur matériel choisi d'après le codec de la source.

### FFmpeg d'analyse sur PC (VMAF)
- Script `native/build-host-vmaf.sh` : il compile FFmpeg 9.1, libvmaf 3.2.1 et dav1d 1.5.5 pour Linux x86_64, sans assembleur x86 (nasm absent).
- Meson 1.12.1 est téléchargé et lancé depuis ses sources, sans rien installer sur le système.
- Résultat dans `native/out/host/bin/ffmpeg`, avec les filtres `libvmaf`, `xpsnr`, `ssim` et `psnr`.

### Application v0 (interface de base)
Écran unique en Compose :
- **choix d'une vidéo** avec le Photo Picker : nom, taille, durée, résolution et débit ;
- **choix d'un préréglage** :
  - Équilibré : AV1 CRF 35, 1080p max ;
  - Taille minimale : AV1 CRF 42, 720p, mono 32 kb/s ;
  - Compatible : x265 ;
  - Rapide : HEVC matériel avec débit calculé ;
- **compression** avec affichage de l'avancement : pourcentage, vitesse, temps écoulé et restant, taille courante, bouton Annuler ;
- **résultat** : avant/après, gain, boutons Ouvrir et Partager. L'écran reste allumé pendant la compression.

Intégration de FFmpeg (décision prise) :
- L'**exécutable** FFmpeg est embarqué sous le nom `lib/arm64-v8a/libffmpeg.so`. Une tâche Gradle le copie depuis `native/out` et `useLegacyPackaging = true` le fait extraire à l'installation.
- Il est lancé dans un **processus séparé** par un petit helper JNI (`app/src/main/cpp/process_spawn.c`, `posix_spawn`).
- La vidéo choisie est transmise **sans copie** : le descripteur ouvert par `ContentResolver` est hérité par FFmpeg sous le numéro 3, et FFmpeg le lit avec `-fd 3 -i fd:`.
- La progression est lue sur `-progress pipe:1` (stdout), et le journal sur stderr (les 40 dernières lignes s'affichent en cas d'erreur).
- L'annulation tue le processus (SIGKILL).
- La sortie est écrite dans le cache de l'app, puis copiée dans `Movies/CompressIt/<nom>_compressit.mp4` via MediaStore (aucune permission requise).
- Fichiers Kotlin :
  - `engine/NativeProcess.kt`, `FfmpegRunner.kt`, `VideoInfo.kt`, `Preset.kt`, `MediaStoreSaver.kt` ;
  - `MainViewModel.kt` et `ui/MainScreen.kt`.
- **Premier essai de bout en bout sur le S23 réussi.** Même vidéo (80 s, 720p), préréglage Équilibré : 13,82 Mo → **10,62 Mo (−23 %) en 11 s, soit 8,2× le temps réel, écran allumé**. À comparer avec 16 s via adb écran éteint ; la taille est identique. Le fichier est bien enregistré dans `Movies/CompressIt/`.
- Bug corrigé : avec `POSIX_SPAWN_SETSIGDEF`, bionic termine l'enfant (code 127) si un `sigaction()` échoue. Or c'était le cas pour SIGKILL et SIGSTOP. L'ensemble de signaux est maintenant limité à 1..31, sans SIGKILL ni SIGSTOP.
- Défaut connu : avec le Photo Picker, le nom affiché est un identifiant (`1000013126.mp4`) et non le nom réel. Le fichier de sortie s'appelle donc `1000013126_compressit.mp4`. À améliorer, par exemple avec un nom horodaté.

### Compression en arrière-plan (service de premier plan)
- **`CompressionManager`** (au niveau de l'application, dans `CompressItApp`) exécute la compression. Elle continue donc après la fermeture de l'écran de l'app. Le ViewModel ne fait plus qu'observer son état.
- **`CompressionService`** est le service de premier plan :
  - type `mediaProcessing` sur Android 15+, `dataSync` sur Android 13-14 ;
  - **wake lock partiel** (CPU éveillé écran éteint, 6 h maximum) ;
  - notification d'avancement (pourcentage, vitesse, temps restant, bouton **Annuler**), mise à jour au plus une fois par seconde ;
  - à la fin, une notification de résultat (taille avant/après, gain), qui ouvre la vidéo quand on la touche ;
  - `onTimeout` (Android 15+) annule proprement la compression.
- Permission de notification demandée au premier appui sur « Compresser ». La compression démarre même si elle est refusée.
- Bug rencontré sur le S23 (Android 17) : `ServiceCompat.startForeground` transmettait un type de service « none », ce qui provoquait une `InvalidForegroundServiceTypeException` et le plantage de l'app. On appelle maintenant directement `Service.startForeground(id, notif, type)`, disponible depuis l'API 29. **Le correctif est installé, mais pas encore validé sur le téléphone.**

### Retours de l'utilisateur et corrections (même jour)
- **Compression en arrière-plan validée** : la notification s'affiche et se met à jour, le résultat arrive. Écran éteint, l'encodage est nettement plus lent (bridage Samsung). L'utilisateur l'accepte, pour garder l'app simple.
- **Décalage son/image avec les préréglages AV1** (vidéo de 2:55), absent en HEVC.
  - **Diagnostic** : décodés par FFmpeg, les fichiers sont parfaitement synchronisés : 0 ms au début, à 1 min, à 2 min et à la fin, pour le son (corrélation avec la source) comme pour l'image (corrélation de luminance). Les fichiers de test obtenus en échangeant les pistes désignent le coupable : `TEST_B_hevc_opus` est décalé. **C'est la lecture d'Opus dans un MP4 par le lecteur du téléphone qui pose problème.**
  - **Correction** : le son des préréglages AV1 passe en **AAC**. Équilibré : 96 kb/s (au lieu d'Opus 64k). Taille minimale : 48 kb/s mono (au lieu d'Opus 32k mono). Le surcoût est d'environ 0,1 à 0,25 Mo par minute.
  - Piège de mesure : la corrélation de luminance n'est pas fiable sur une vidéo très uniforme (scène de nuit, écart-type de 5 contre 20 à 30). Elle avait donné un faux décalage de 150 ms.

### Résolutions 480p et 360p
- La résolution est maintenant **séparée du préréglage**, avec une rangée de boutons **1080p · 720p · 480p · 360p**. Choisir un préréglage sélectionne sa résolution par défaut (Équilibré 1080p, Taille minimale 720p, Compatible 1080p, Rapide 1080p), et on peut la changer ensuite. AV1, x265 et HEVC matériel sont ainsi disponibles dans toutes les résolutions, sans multiplier les préréglages.
- La vidéo n'est jamais agrandie. Si la source est déjà plus petite que la résolution choisie, un message l'indique.
- HEVC matériel : le plafond de débit dépend de la résolution de sortie (1080p : 4 Mb/s, 720p : 2 Mb/s, 480p : 1 Mb/s, 360p : 600 kb/s).
- Test des trois encodeurs sur le S23 via adb, sur 30 s de la vidéo de 2:55 (720×1280, déjà compressée). Tout fonctionne en 854×480 et 640×360 :

  | | AV1 CRF 42 | x265 CRF 28 | HEVC matériel 700 kb/s |
  |---|---|---|---|
  | 480p | 1,08 Mo | 0,95 Mo | 2,86 Mo |
  | 360p | 0,80 Mo | 0,71 Mo | 2,84 Mo |

### Refonte visuelle (Material 3 Expressive)
- Compose BOM **2026.11.01** (Material 3 Expressive). Il exige `compileSdk` 37.1 (`minorApiLevel = 1`). Thème `MaterialExpressiveTheme` avec les animations « ressort » (`MotionScheme.expressive()`).
- **En-tête** : grande barre de titre flexible, qui se replie au défilement, avec un sous-titre.
- **Vidéo** :
  - sans vidéo, une carte d'accueil (icône sur forme « cookie », bouton « Parcourir mes vidéos ») ;
  - avec une vidéo, une **miniature** en 16:9 (MediaStore, sinon image à 1 s) avec la durée en pastille, puis le nom, la taille, la définition et le débit.
- **Préréglages** : grille 2×2 de cartes, chacune avec une icône sur une forme Material (trèfle, cookie, pentagone, étoile). La carte choisie change de couleur, s'arrondit, et sa forme pivote. Les descriptions ont été raccourcies, car la résolution est maintenant choisie à part.
- **Résolution** : groupe de boutons connectés (`ToggleButton`).
- **Compression** :
  - pendant l'encodage, un anneau de progression ondulé avec le pourcentage et la vitesse au centre, et des pastilles pour le temps restant, le temps écoulé et la taille actuelle ;
  - à la fin, une carte avec le gain en grand et les boutons Ouvrir et Partager ;
  - en cas d'erreur, une carte d'erreur.
- **Bouton principal** (Compresser / Annuler) fixé en bas de l'écran.
- Icônes : `material-icons-core`, complété par 5 icônes Material Symbols définies dans `ui/AppIcons.kt`, pour éviter la bibliothèque étendue (très lourde).
- **Icône de l'app** : vignette vidéo blanche entre deux flèches de compression, sur un dégradé violet, avec une couche monochrome (icônes à thème). Les `.webp` du modèle de projet ont été supprimés (inutiles avec minSdk 33).
- La session a été interrompue par manque de RAM pendant la compilation de FFmpeg. `build-ffmpeg.sh` accepte maintenant `JOBS=4` pour limiter le parallélisme.

### Décodeur AV1 (dav1d)
- FFmpeg intègre maintenant **dav1d 1.5.5** (compilé avec Meson 1.12.1), ce qui lui permet de décoder les sources AV1, y compris les vidéos produites par l'app. **Pas encore testé sur le téléphone.**

### Prochaines étapes
1. Essayer la nouvelle interface sur le S23 (thème clair et sombre, petite police et grande police).
2. Vérifier que le décalage a disparu avec AAC (vidéo de 2:55, préréglages Équilibré et Taille minimale).
3. Tests par l'utilisateur depuis l'app : vidéos de l'appareil photo, qualité visuelle.
4. Calculer le VMAF des vidéos produites, sur PC.
5. « Ouvrir avec / Partager vers », estimation de la taille, nom de fichier de sortie lisible.
