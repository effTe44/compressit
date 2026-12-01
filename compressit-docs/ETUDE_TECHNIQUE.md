# CompressIt : étude technique

*Application Android de compression vidéo locale. Étude réalisée le 1er décembre 2026, mise à jour le même jour avec les décisions du §0.*

---

## 0. Décisions prises

| Sujet | Décision | Conséquence technique |
|---|---|---|
| Distribution | **Open source** | Application sous **GPL v3**. FFmpeg peut être compilé en GPL, ce qui permet d'inclure **x265** (et x264 si besoin). |
| Lecture des vidéos produites | Surtout sur des **appareils récents** ; la compatibilité large reste une option | Par défaut : **AV1 + Opus** dans un MP4. Option « Compatible » : **HEVC (x265) + AAC**. |
| Durée typique | **1 à 5 minutes** | L'encodage logiciel AV1 est viable comme mode **par défaut** (voir §9). Un mode matériel « rapide » n'est plus prioritaire. |
| Téléphone de test | **Galaxy S23** (Snapdragon 8 Gen 2 for Galaxy) | Encodeurs matériels H.264 et HEVC, **pas d'encodeur AV1 matériel**, mais un **décodeur AV1 matériel**, donc les fichiers AV1 se lisent sans effort. CPU : 1× Cortex-X3, 2× A715, 2× A710, 3× A510. |
| HDR | **Hors périmètre** pour la v1 | Si la source est HDR (option « HDR10+ » de l'appareil photo, désactivée par défaut), afficher un avertissement. Une conversion automatique en SDR viendra plus tard. |
| Fonctions en plus | Seulement **« Ouvrir avec / Partager vers CompressIt »** | Intent filters `ACTION_VIEW` et `ACTION_SEND` sur `video/*` (voir §8.2). |

### Ce que ces décisions changent dans la recommandation

- **v1 : un seul moteur, FFmpeg.** Les vidéos font 1 à 5 minutes et le S23 est puissant : l'encodage logiciel prendra de l'ordre de la durée de la vidéo, à confirmer au prototype. Cela évite de maintenir deux moteurs.
- Le **mode « Rapide » matériel** passe en option. On essaiera d'abord l'encodeur `hevc_mediacodec`, qui fonctionne **à l'intérieur de FFmpeg**, pour garder un seul moteur. Media3 Transformer reste la solution de repli si cet encodeur se révèle insuffisant.
- La licence GPL étant acceptée, la question LGPL/GPL ne se pose plus. On reste prudent sur les brevets HEVC : distribuer x265 dans une application gratuite et open source (GitHub, F-Droid) est la pratique courante, mais ce n'est pas un avis juridique.

---

## 1. Résumé et recommandation

| Question | Réponse courte |
|---|---|
| FFmpeg est-il le bon outil ? | **Oui pour la compression maximale.** C'est le seul moyen réaliste d'avoir des encodeurs **logiciels** de haute qualité (SVT-AV1, x265, Opus) sur le téléphone. |
| Peut-on s'en passer ? | Oui pour un mode **rapide** : **Media3 Transformer** (Google) utilise les encodeurs **matériels** du téléphone. C'est 10 à 50 fois plus rapide, mais à qualité égale les fichiers sont nettement plus gros. |
| Recommandation | ~~Deux moteurs.~~ **Mise à jour (§0) : un seul moteur FFmpeg en v1**, compilé par nos soins (arm64 uniquement, GPL) avec **SVT-AV1 + x265 + Opus**. Un mode rapide matériel est possible avec `hevc_mediacodec`, ou en dernier recours avec Media3 Transformer. |
| Comment obtenir FFmpeg ? | FFmpegKit, la référence historique, a été **abandonné** (archivé en janvier 2025, binaires retirés de Maven Central en avril 2025). Il faut soit un fork communautaire, soit **notre propre build** (recommandé). |
| Estimation de la taille | **Exacte à ±3-5 %** en mode « débit cible » ou « taille cible », par un simple calcul. **±10-20 %** en mode « qualité constante », en encodant quelques extraits courts puis en extrapolant. |
| Fonction phare suggérée | Le mode **« taille cible »** : l'utilisateur choisit « 10 Mo » et l'application calcule le débit, puis encode en 2 passes. |

---

## 2. Ce qui détermine la taille d'une vidéo

```
taille ≈ (débit vidéo + débit audio) × durée / 8  +  surcoût du conteneur (~0,5-2 %)
```

Les leviers, du plus efficace au moins efficace :

| Levier | Gain typique | Remarque |
|---|---|---|
| **Codec vidéo** (H.264 → HEVC → AV1) | HEVC : −30 à −50 % vs H.264. AV1 : encore −20 à −30 % vs HEVC (encodeurs logiciels) | C'est le plus gros gain « gratuit » en qualité. |
| **Encodeur logiciel ou matériel** | Le logiciel lent est souvent 30 à 50 % plus petit que le matériel, à qualité perçue égale | C'est l'argument principal pour FFmpeg. |
| **Résolution** (4K → 1080p → 720p) | Le nombre de pixels est divisé par 2,25 à chaque palier | Le débit nécessaire baisse moins vite que le nombre de pixels (environ ×0,5 à ×0,6 par palier). |
| **Débit / qualité (CRF)** | Continu | C'est le réglage principal en mode avancé. |
| **Images par seconde** (60 → 30 fps) | −20 à −35 % | Les vidéos de téléphone sont souvent en 60 fps. |
| **Preset de l'encodeur** (vitesse ↔ efficacité) | 5 à 20 % | C'est un compromis entre temps d'encodage et taille. |
| **Audio** | Faible sur les vidéos longues, mais sensible sur les fichiers très compressés | Avec Opus, 32-48 kb/s en stéréo ou 24 kb/s en mono suffisent pour la voix. Supprimer l'audio est aussi possible. |
| **Mono, fréquence d'échantillonnage** | Petit | Utile seulement aux très bas débits. |
| **Métadonnées, pistes en trop** (sous-titres, pistes de données, miniatures) | Petit | À retirer systématiquement. |

**Ordres de grandeur** pour 1 minute de vidéo :
- Source smartphone en 4K30 HEVC : ~ 250 à 400 Mo.
- 1080p AV1 en qualité « bonne » (~2-3 Mb/s) : ~ 15 à 22 Mo.
- 720p AV1 en qualité « partage » (~0,8-1,2 Mb/s) : ~ 6 à 9 Mo.
- Audio Opus à 48 kb/s : ~ 0,36 Mo.

---

## 3. Encodage matériel ou logiciel : le point clé

Les téléphones récents ont deux façons d'encoder :

| | **Matériel** (MediaCodec, puce dédiée du SoC) | **Logiciel** (CPU : SVT-AV1, x265, x264) |
|---|---|---|
| Vitesse (1080p) | Très rapide : 100 à 300+ images/s | Lent : ~5 à 40 images/s selon le codec et le preset |
| Batterie / chauffe | Faible | Forte. Une vidéo longue fait chauffer le téléphone et la vitesse baisse (throttling). |
| Efficacité (taille à qualité égale) | Moyenne. Très mauvaise à bas débit (blocs, flou). | **Excellente** |
| Mode « qualité constante » | Rarement disponible (`BITRATE_MODE_CQ` est peu supporté en vidéo) | CRF ou CQP disponibles partout |
| Codecs disponibles | H.264 et HEVC partout. **AV1 seulement sur quelques puces** (Google Tensor G3 et suivantes). Le Snapdragon 8 Elite et l'Exynos 2500 n'ont pas d'encodeur AV1 matériel. | Tous (AV1, HEVC, H.264, VP9) |
| Réglages fins | Limités (débit, profil, intervalle d'images clés) | Complets |

Conclusion : l'objectif « réduire au maximum la taille » impose un encodeur **logiciel**. L'encodeur matériel reste très utile pour un mode rapide et pour les vidéos longues (au-delà de 10 minutes en 4K, l'encodage logiciel peut prendre plus de temps que la durée de la vidéo).

---

## 4. Outils et bibliothèques évalués

### 4.1 Media3 Transformer (Google, AndroidX). Recommandé pour le mode rapide

- La bibliothèque officielle de Google pour l'édition et le transcodage, basée sur MediaCodec. Elle est activement maintenue : la version 1.9.0 de décembre 2025 utilise désormais par défaut son propre muxer MP4 (`InAppMp4Muxer`).
- **Ce qu'elle permet :**
  - Changer la résolution (`Presentation.createForHeight(720)`).
  - Choisir le codec de sortie (H.264, HEVC, et AV1 si le téléphone a un encodeur AV1).
  - Régler le débit et le mode de débit (`VideoEncoderSettings`).
  - Réduire les images par seconde (`FrameDropEffect`).
  - Traiter l'audio : mixage en mono (`ChannelMixingAudioProcessor`), rééchantillonnage, suppression (`setRemoveAudio`).
  - Couper la vidéo, gérer la rotation, convertir le HDR en SDR (tone-mapping).
  - Reprendre un export interrompu et suivre la progression.
- **Audio :** l'encodeur AAC d'Android sait produire du **HE-AAC v1/v2**, beaucoup plus efficace que l'AAC-LC à bas débit (32-48 kb/s). Android ≥ 10 a aussi un encodeur Opus, mais sa prise en charge par le muxer MP4 est à vérifier.
- **Points forts :** API Kotlin propre, aucune dépendance native, APK léger, rapide, consomme peu, licence Apache 2.0.
- **Limites :** dépend de la qualité de l'encodeur matériel du téléphone. Pas d'AV1 logiciel. Le contrôle fin est limité.

### 4.2 FFmpeg (via JNI). Recommandé pour le mode taille minimale

FFmpeg apporte les meilleurs encodeurs logiciels et un contrôle total :

| Encodeur (bibliothèque) | Rôle | Licence | Commentaire |
|---|---|---|---|
| **libsvtav1** (SVT-AV1) | **AV1, choix principal** | BSD-3-Clause-Clear + licence de brevets AOM | Le meilleur rapport vitesse/efficacité en AV1. Optimisations ARM NEON/SVE2 importantes depuis les versions 2.x (contributions d'Arm). Presets 0 (lent) à 13 (rapide) ; pour un téléphone, les presets 8 à 10 sont réalistes. |
| libaom-av1 | AV1, alternative | BSD-2 | Plus lent que SVT-AV1 à efficacité comparable. |
| **libx265** | HEVC | **GPL v2+** | Très efficace, et le HEVC est plus compatible que l'AV1 côté lecture. Il rend toute l'application GPL (voir §7). |
| libx264 | H.264 | **GPL v2+** | Compatibilité maximale, mais efficacité moindre. |
| libvpx-vp9 | VP9 | BSD | Lent, moins bon que SVT-AV1. Peu d'intérêt ici. |
| **libopus** | **Audio, choix principal** | BSD | Le meilleur codec audio à bas débit. 24-64 kb/s excellents. |
| aac (natif FFmpeg) | Audio AAC-LC | LGPL | Correct à ≥ 96-128 kb/s, faible en dessous. Pas de HE-AAC sans `libfdk_aac`, dont la licence est incompatible avec la GPL et la redistribution. |
| h264_mediacodec / hevc_mediacodec | Encodeurs **matériels** utilisés depuis FFmpeg (≥ 6.0) | LGPL | Permettraient en théorie un moteur unique. Moins mûrs et moins pratiques que Transformer (copies mémoire, HDR, rotation). À garder en réserve. |

**Comment obtenir FFmpeg pour Android en 2026 :**

| Option | Avantages | Inconvénients |
|---|---|---|
| **FFmpegKit (arthenica)**, version d'origine | Une API simple (`FFmpegKit.execute("-i ...")`) | **Abandonné** : archivé en janvier 2025, binaires retirés en avril 2025. Exclu. |
| **Forks communautaires** (`dev.ffmpegkit-maintained:ffmpeg`, `ffmpeg-kit-android-16KB`…) | Même API, intégration rapide. Variantes LGPL ou GPL. Certains forks sont alignés sur 16 Ko. | Maintenance incertaine, une seule personne derrière. La présence de **SVT-AV1** dans les builds n'est **pas confirmée**. Selon certaines sources, des fonctions seraient payantes. Risque d'approvisionnement. |
| **Build maison** : FFmpeg + SVT-AV1 + Opus (+ dav1d), compilé avec le NDK r28+ pour **arm64-v8a uniquement**, puis un petit wrapper JNI | Choix exact des codecs, binaire léger (~10-20 Mo), alignement 16 Ko natif (NDK r28+), licence maîtrisée (on peut rester **LGPL** sans x264/x265), aucune dépendance à un tiers | Travail initial : scripts de compilation, wrapper JNI, gestion des logs et de la progression. On peut s'inspirer de `ffmpeg-android-maker` et du code de FFmpegKit, qui reste lisible. |

→ **Recommandation : build maison.** C'est un investissement ponctuel de quelques jours, ensuite stable. On peut prototyper avec un fork en attendant.

**Mode d'intégration :** on peut soit embarquer `fftools` (le code de la commande `ffmpeg`) sous forme de bibliothèque et l'appeler avec des arguments, comme le faisait FFmpegKit, soit utiliser directement les API libav* (plus de contrôle, beaucoup plus de code). **Le premier choix est recommandé** : la progression se lit dans les statistiques (`-progress`), et l'annulation passe par un drapeau.

### 4.3 Autres options écartées

| Option | Raison du rejet |
|---|---|
| MediaCodec + MediaMuxer en direct | Ce sont les mêmes encodeurs que Transformer, avec beaucoup plus de code à écrire (surfaces, synchronisation audio/vidéo, rotation, HDR). Transformer le fait mieux. |
| LiTr (LinkedIn) | Basé sur MediaCodec, maintenance ralentie. Transformer l'a remplacé dans les faits. |
| LightCompressor, « Compressor » et bibliothèques similaires | H.264 matériel uniquement, peu de réglages. Ne répondent pas à l'objectif « taille minimale ». |
| Encodeurs appelés en JNI sans FFmpeg (SVT-AV1 seul…) | Il faudrait réécrire tout le décodage, le redimensionnement, l'audio et le muxage. FFmpeg le fait déjà. |
| Encodage dans le cloud | Exclu par le cahier des charges (traitement local). |

---

## 5. Choix des codecs et des conteneurs

### Vidéo

| Profil | Codec | Usage |
|---|---|---|
| **Taille minimale** | AV1 (SVT-AV1, CRF ~35-45, preset 8-10) | Archivage, envoi entre appareils récents. Lu par Android ≥ 10 (décodeur logiciel dav1d/libgav1, matériel sur les puces récentes), par les navigateurs modernes et par VLC. Lecture plus incertaine sur les vieux appareils. |
| **Compromis** | HEVC (x265 ou matériel) | Bonne compatibilité : iOS, Android, Windows avec extension. |
| **Compatibilité maximale** | H.264 | Lisible partout, mais fichiers plus gros. |

### Audio

| Profil | Codec | Débit conseillé |
|---|---|---|
| Taille minimale | **Opus** | 24 kb/s mono (voix) à 64 kb/s stéréo (musique) |
| Compatibilité | AAC-LC, ou HE-AAC via Transformer | 64-128 kb/s (AAC-LC), 32-48 kb/s (HE-AAC) |
| Aucun | Piste supprimée | 0 |

### Conteneurs
- **MP4** est le meilleur choix par défaut : il accepte AV1 + Opus, est reconnu par la galerie Android et se partage facilement. Les combinaisons AV1 + AAC et HEVC + AAC sont les plus sûres.
- **MKV / WebM** : une alternative pour AV1 + Opus. Moins bien prise en charge par les galeries et les messageries.
- **À vérifier pendant le prototype** : la lecture d'un MP4 AV1 + Opus sur WhatsApp, Telegram, iOS et la galerie Samsung.

---

## 6. Estimer la taille avant de compresser

C'est faisable, avec une précision qui dépend du mode de contrôle du débit.

### 6.1 Mode « débit cible » ou « taille cible » : estimation quasi exacte

```
taille_estimée = (débit_vidéo + débit_audio) × durée / 8 × 1,01
```
- La durée, la résolution et les fps de la source se lisent instantanément (avec `MediaMetadataRetriever` ou `ffprobe`).
- Avec FFmpeg en **2 passes** (ou en VBR « capped »), l'écart reste typiquement à ±2-5 %.
- Avec l'encodeur matériel en VBR, l'écart est de ±5-15 % selon les téléphones.
- **On peut inverser le calcul pour le mode « taille cible »** : l'utilisateur saisit « 8 Mo », et on calcule `débit_vidéo = 8 Mo × 8 / durée − débit_audio`. Ce mode est très utile pour les limites de pièces jointes (Discord, e-mail…).
- Si le débit calculé est trop bas pour la résolution choisie, on **suggère automatiquement une résolution plus faible**, selon un seuil de bits par pixel (par exemple < 0,02 bpp en AV1 → proposer une résolution inférieure).

### 6.2 Mode « qualité constante » (CRF) : estimation par échantillonnage

En CRF, la taille dépend du contenu : une scène statique est petite, de l'eau ou de la foule est énorme. Méthode proposée :
1. Extraire **N échantillons** répartis sur la vidéo, par exemple 5 × 2 secondes, ou 3 % de la durée.
2. Les encoder **avec exactement les réglages choisis**, ce qui prend quelques secondes.
3. Extrapoler : `taille ≈ Σ taille_échantillons / Σ durée_échantillons × durée_totale + audio`.
4. Afficher une fourchette, par exemple **« ≈ 42 Mo (38-47 Mo) »**.

- La précision typique est de ±10-20 %, meilleure avec davantage d'échantillons.
- Bonus : la vitesse d'encodage mesurée sur les échantillons donne aussi une **estimation du temps de compression**.
- Pour un affichage instantané pendant que l'utilisateur bouge les curseurs, on utilise un **modèle heuristique**. Il part d'une table « bits par pixel » par codec et par niveau de CRF, ajustée par la complexité de la source (estimée d'après son propre débit et sa résolution). On l'affine ensuite par l'échantillonnage, en arrière-plan, ou quand l'utilisateur s'arrête sur un réglage.

### 6.3 Garde-fous
- Si la taille estimée dépasse ~90 % de la taille d'origine, prévenir l'utilisateur (« Cette vidéo est déjà très compressée »).
- Afficher la taille d'origine, la taille estimée et le gain en pourcentage.

---

## 7. Contraintes de la plateforme et points de vigilance

| Sujet | Détail | Conséquence |
|---|---|---|
| **Licences** | Avec x264 ou x265, FFmpeg passe en GPL, et l'**application entière doit être distribuée sous GPL**, code source publié. Sans eux (SVT-AV1, Opus, dav1d, AAC natif), FFmpeg reste en **LGPL**, ce qui suffit pour une application propriétaire en liaison dynamique (`.so`). | **Décidé : open source sous GPL v3**, x265 inclus. Ne jamais inclure `libfdk_aac`, dont la licence est incompatible avec la GPL. |
| **Brevets** | AV1 et Opus sont libres de redevances (des revendications de pools existent, sans effet pratique pour une petite application). HEVC est couvert par des brevets ; un encodeur matériel du téléphone est déjà licencié, alors qu'x265 embarqué ne l'est pas. | Un argument de plus pour : AV1 en logiciel, HEVC en matériel. |
| **Pages mémoire de 16 Ko** | Depuis novembre 2025, Google Play exige que les bibliothèques natives des applications ciblant Android 15+ soient alignées sur 16 Ko. | NDK r28+ (aligné par défaut). Si on utilise un fork, en choisir un compatible. |
| **Taille de l'APK** | Un FFmpeg complet multi-architecture pèse 50 à 100 Mo. | Ne livrer que **arm64-v8a** (cohérent avec la cible « téléphones récents ») et réduire FFmpeg (`--disable-everything` puis activer seulement le nécessaire) : ~10-20 Mo. |
| **Exécution en arrière-plan** | Un encodage logiciel peut durer plusieurs minutes. | Service de premier plan de type `mediaProcessing` (Android 15+, durée limitée à ~6 h par 24 h), notification de progression, `WakeLock` partiel. |
| **Chauffe et batterie** | Un encodage logiciel prolongé fait baisser les fréquences du CPU. | Surveiller `PowerManager.getThermalHeadroom()`, proposer « encoder seulement en charge », limiter le nombre de threads. |
| **Vidéos HDR** (HLG, HDR10, Dolby Vision, fréquentes sur les téléphones récents) | Mal gérées, elles donnent des couleurs délavées. | Choisir entre garder le HDR (AV1/HEVC 10 bits + métadonnées) et convertir en SDR. Transformer convertit nativement ; côté FFmpeg, il faut `zscale` (zimg) ou un filtre de tone-mapping. |
| **Rotation et fréquence d'images variable** | Les vidéos de téléphone ont une métadonnée de rotation et souvent une fréquence d'images variable. | Tester la conservation de l'orientation ; forcer une fréquence fixe si nécessaire. |
| **Accès aux fichiers** | Pas de chemin de fichier direct sur Android récent. | Sélecteur de médias (Photo Picker) en entrée, `MediaStore` en sortie (dossier `Movies/CompressIt`). FFmpeg peut lire via `pipe:` ou un descripteur `/proc/self/fd/N`. |
| **Décodage de la source** | Décoder en logiciel une vidéo 4K HEVC 10 bits coûte cher au CPU. | Côté FFmpeg, utiliser le **décodeur MediaCodec** (`hevc_mediacodec`) pour réserver le CPU à l'encodeur AV1. À mesurer. |

---

## 8. Architecture proposée (mise à jour avec les décisions du §0)

```
 Entrées : bouton « Choisir une vidéo » (Photo Picker)
           « Ouvrir avec » / « Partager vers » (ACTION_VIEW / ACTION_SEND video/*)
                                   │ content:// URI
┌──────────────────────────── UI (Jetpack Compose) ───────────────────────────┐
│  Aperçu de la source (durée, résolution, taille, codec)                       │
│  → Préréglages (Équilibré / Taille min. / Compatible / Taille cible)          │
│  → Panneau « Avancé » repliable (résolution, codec, CRF/débit, fps, audio)    │
│  → Estimation en direct (taille, gain %, durée) → Compresser → Résultat       │
└──────────────────────────────────┬───────────────────────────────────────────┘
                                   │ CompressionRequest
                                   ▼
        Moteur FFmpeg (JNI, arm64-v8a, GPL)
        Encodeurs : libsvtav1, libx265, libopus, aac (natif)
                    [option] hevc_mediacodec pour un mode rapide matériel
        Décodage : hevc/h264_mediacodec (matériel) ou logiciel en secours
                                   │
        SizeEstimator (calcul exact / échantillonnage / heuristique)
        CompressionService (service de premier plan, progression, annulation)
        MediaStore (Movies/CompressIt) + bouton Partager
```

- **Langage et interface :** Kotlin, Jetpack Compose, Material 3, une seule activité, un ViewModel.
- **Android minimal : 13 (API 33)**, fixé à la création du projet. Le S23 est sous Android 15/16 (One UI 7/8). Type de service de premier plan : `mediaProcessing` à partir d'Android 15, `dataSync` en dessous.
- Le moteur implémente une interface `CompressionEngine` (`estimate()`, `compress()`, `cancel()`). On pourra y brancher plus tard un moteur Transformer sans toucher à l'interface utilisateur.

### 8.1 Préréglages (UI minimaliste)

| Préréglage | Vidéo | Audio | Usage |
|---|---|---|---|
| **Équilibré** (par défaut) | 1080p max, AV1 CRF ~35, preset ~9, fps de la source plafonné à 30 | Opus 64 kb/s | Garder ses vidéos en bonne qualité |
| **Taille minimale** | 720p, AV1 CRF ~42, 30 fps | Opus 32 kb/s mono | Réduction maximale |
| **Compatible** | 1080p, HEVC (x265 CRF ~28, `fast`) | AAC 96 kb/s | Partager avec des appareils anciens ou des iPhone |
| **Taille cible** | AV1 en 2 passes, résolution choisie selon le débit | Opus 32-48 kb/s | « Il faut que ça fasse moins de X Mo » |

Les valeurs de CRF et de preset sont provisoires : le prototype les fixera (§9).

### 8.2 « Ouvrir avec » et « Partager vers CompressIt »

- Dans `AndroidManifest.xml`, déclarer deux intent filters sur l'activité principale :
  - `ACTION_VIEW` avec `mimeType="video/*"`, qui fait apparaître l'application dans « Ouvrir avec » ;
  - `ACTION_SEND` avec `mimeType="video/*"`, qui la fait apparaître dans le menu de partage de la galerie.
- On reçoit une URI `content://` avec une autorisation de lecture **temporaire**. Il faut la lire tant que l'activité ou le service la détient, ou la transmettre au service avec `FLAG_GRANT_READ_URI_PERMISSION`. On ne doit pas la stocker pour plus tard.
- Pour la passer à FFmpeg : `ContentResolver.openFileDescriptor(uri, "r")`, puis le chemin `/proc/self/fd/<n>` (ou `fd:` / `pipe:`). FFmpeg ≥ 7.1 sait aussi lire directement les URI `content://` Android si on le compile avec JNI, à vérifier au prototype.
- En sortie : écriture dans `MediaStore` (`Movies/CompressIt`), avec un bouton « Partager » et un bouton « Ouvrir » à la fin.

---

## 9. Prototype à mener avant de développer l'application

Il faut d'abord mesurer sur le **Galaxy S23** (1 à 2 jours) :
1. Compiler un FFmpeg minimal en GPL pour arm64 avec le NDK r28+ : SVT-AV1, x265, Opus, dav1d, MediaCodec et JNI. L'appeler depuis une application de test.
2. Filmer 3 vidéos d'1 minute avec l'appareil photo du S23 : une statique, une avec du mouvement, une de nuit (bruit). En 1080p30, qui est le réglage par défaut et produit du **H.264 à ~17 Mb/s, soit ~130 Mo/min**, puis en 4K30.
3. Les encoder avec :
   - SVT-AV1, presets 8, 10 et 12, en 1080p et 720p ;
   - x265 en `fast` et `medium` ;
   - `hevc_mediacodec` (matériel, depuis FFmpeg), pour valider le futur mode rapide.
4. Pour chaque essai, mesurer : images par seconde, temps total, taille, température et baisse de vitesse sur une vidéo de 5 minutes, et qualité (VMAF calculé sur PC).
5. Mesurer le gain du décodage matériel (`*_mediacodec`) par rapport au logiciel, surtout pour les sources 4K.
6. Valider la précision de l'estimation par échantillonnage (écart entre estimation et taille réelle).
7. Vérifier la lecture des MP4 AV1 + Opus : galerie Samsung, VLC, WhatsApp, navigateur.

**Objectif à confirmer :** une vidéo 1080p d'1 minute compressée en AV1 en **≤ 1 à 2 minutes** (soit ≥ 15-30 images/s), pour un gain de taille de **≥ 85 %** par rapport à la source.

---

## 10. Questions

Toutes les questions de la première version de l'étude sont tranchées (voir §0). Il reste deux points secondaires, qui pourront être décidés au moment du développement :
- **Publication :** GitHub seul, ou aussi F-Droid ou le Play Store ? Cela ne change rien à la v1.
- **Langue de l'interface :** français seul, ou français et anglais ?

## 11. Étapes suivantes

1. Créer le projet Android : Kotlin, Compose, minSdk 33, arm64-v8a uniquement.
2. Écrire le script de compilation de FFmpeg (avec SVT-AV1, x265, Opus, dav1d) et le wrapper JNI : exécution, progression, annulation.
3. Faire le prototype du §9 sur le S23 et fixer les préréglages.
4. Développer l'interface (sélection, « Ouvrir avec », préréglages, estimation, compression, résultat).
5. Ajouter l'estimation par échantillonnage et le mode « taille cible ».

---

## Sources

- FFmpegKit retiré : [dev.to – FFmpegKit is retired](https://dev.to/lucquebec/ffmpegkit-is-retired-heres-how-to-fix-your-android-build-ndk-r26c-patch-35j0), [IT Path Solutions – FFmpegKit shutdown](https://www.itpathsolutions.com/ffmpegkit-shutdown-what-to-do-next), [arthenica/ffmpeg-kit – Licence](https://github.com/arthenica/ffmpeg-kit/wiki/License)
- Forks : [ffmpegkit-maintained (LibHunt)](https://www.libhunt.com/r/ffmpegkit-maintained/ffmpeg), [Maven Central – dev.ffmpegkit-maintained](https://central.sonatype.com/artifact/dev.ffmpegkit-maintained/ffmpeg), [ffmpeg-kit-android-16KB](https://github.com/moizhassankh/ffmpeg-kit-android-16KB)
- Media3 : [Media3 1.9.0 – What's new (Android Developers Blog)](https://android-developers.googleblog.com/2025/12/media3-190-whats-new.html), [Media3 – What's new](https://developer.android.com/blog/posts/media3-whats-new?hl=en)
- Encodage AV1 matériel : [Android Authority – Pixel 10 AV1/VP9](https://www.androidauthority.com/pixel-10-video-recording-av1-vp9-3586429), [Notebookcheck – Tensor G3 AV1 encode](https://www.notebookcheck.net/Source-code-confirms-Google-Tensor-G3-as-the-first-smartphone-SoC-to-have-hardware-accelerated-AV1-encoding-support.806980.0.html), [Android Authority – Snapdragon 8 Elite Gen 5](https://www.androidauthority.com/qualcomm-snapdragon-8-elite-gen-5-3599341), [Qualcomm – Snapdragon 8 Elite Gen 5](https://www.qualcomm.com/news/releases/2025/09/snapdragon-8-elite-gen-5--the-world-s-fastest-mobile-system-on-a), [Qualcomm – MediaCodec vendor extensions](https://www.qualcomm.com/developer/blog/2023/07/building-media-rich-android-apps-mediacodec-and-vendor-extensions)
- Codecs Android (CDD) : [Android CDD 5.1 – Media Codecs](https://android.googlesource.com/platform/compatibility/cdd/+/refs/tags/aml_tz3_312511010/5_multimedia/5_1_media-codecs.md)

> Remarque : les vitesses d'encodage et les gains en pourcentage sont des **ordres de grandeur** tirés de l'état de l'art. Ils doivent être confirmés par le prototype (§9) sur le téléphone cible.
