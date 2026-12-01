#!/usr/bin/env bash
# Mesures du prototype (§9 de l'étude) : lance FFmpeg directement sur le téléphone via adb
# et compare encodeurs / presets (temps, vitesse, taille).
#
# Usage :
#   native/bench/bench-device.sh /sdcard/DCIM/Camera/video1.mp4 [/sdcard/.../video2.mp4 ...]
#   CONFIGS="av1_p10 hevc_hw" native/bench/bench-device.sh ...   # sous-ensemble de configs
#   PULL=1 native/bench/bench-device.sh ...                      # rapatrie les sorties (pour VMAF sur PC)
#
# Prérequis : téléphone branché avec le débogage USB, FFmpeg compilé (native/build-ffmpeg.sh).
# Résultats : native/bench/results/<date>/results.csv (+ logs, + sorties si PULL=1)

set -euo pipefail
export LC_ALL=C   # nombres avec un point décimal dans le CSV

BENCH_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
NATIVE_DIR="$(dirname "$BENCH_DIR")"
BIN_DIR="$NATIVE_DIR/out/arm64-v8a/bin"
DEV_DIR=/data/local/tmp/compressit
ADB="${ADB:-adb}"

[[ $# -ge 1 ]] || { sed -n '2,12p' "$0"; exit 2; }
[[ -x "$BIN_DIR/ffmpeg" ]] || { echo "FFmpeg non compilé : lancer native/build-ffmpeg.sh" >&2; exit 1; }
"$ADB" get-state >/dev/null 2>&1 || { echo "Aucun appareil adb connecté" >&2; exit 1; }

# Réduction au côté court = 1080 ou 720 (gère portrait et paysage ; FFmpeg applique la rotation).
# La commande passe par le shell du téléphone (adb shell) : les virgules internes aux
# expressions sont échappées (\,) et le filtre complet est entouré de quotes simples.
SCALE_1080="scale=if(gt(iw\\,ih)\\,-2\\,min(1080\\,iw)):if(gt(iw\\,ih)\\,min(1080\\,ih)\\,-2):flags=bicubic"
SCALE_720="scale=if(gt(iw\\,ih)\\,-2\\,min(720\\,iw)):if(gt(iw\\,ih)\\,min(720\\,ih)\\,-2):flags=bicubic"
FPS30="fps=min(30\\,source_fps)"
AAC96="-c:a aac -b:a 96k"   # pas d'Opus : décalage son/image dans les lecteurs (Opus dans MP4)

# nom | options d'entrée (décodeur) | options de sortie
declare -A CFG_IN CFG_OUT
CFG_OUT[av1_p8]="-vf '$SCALE_1080,$FPS30' -c:v libsvtav1 -preset 8 -crf 35 -pix_fmt yuv420p $AAC96"
CFG_OUT[av1_p10]="-vf '$SCALE_1080,$FPS30' -c:v libsvtav1 -preset 10 -crf 35 -pix_fmt yuv420p $AAC96"
CFG_OUT[av1_p12]="-vf '$SCALE_1080,$FPS30' -c:v libsvtav1 -preset 12 -crf 35 -pix_fmt yuv420p $AAC96"
CFG_OUT[av1_p10_720]="-vf '$SCALE_720,$FPS30' -c:v libsvtav1 -preset 10 -crf 42 -pix_fmt yuv420p -c:a aac -b:a 48k -ac 1"
CFG_OUT[x265_fast]="-vf '$SCALE_1080,$FPS30' -c:v libx265 -preset fast -crf 28 -pix_fmt yuv420p -tag:v hvc1 -c:a aac -b:a 96k"
CFG_OUT[x265_medium]="-vf '$SCALE_1080,$FPS30' -c:v libx265 -preset medium -crf 28 -pix_fmt yuv420p -tag:v hvc1 -c:a aac -b:a 96k"
CFG_OUT[hevc_hw]="-vf '$SCALE_1080,$FPS30,format=nv12' -c:v hevc_mediacodec -b:v 2500k -tag:v hvc1 -c:a aac -b:a 96k"
# Même chose qu'av1_p10, mais avec décodage matériel de la source
# (le décodeur <codec>_mediacodec est choisi d'après le codec de la source, voir HWDEC).
CFG_IN[av1_p10_hwdec]="-c:v HWDEC"
CFG_OUT[av1_p10_hwdec]="${CFG_OUT[av1_p10]}"

ALL_CONFIGS="av1_p8 av1_p10 av1_p12 av1_p10_720 x265_fast x265_medium hevc_hw av1_p10_hwdec"
CONFIGS="${CONFIGS:-$ALL_CONFIGS}"

RUN_DIR="$BENCH_DIR/results/$(date +%Y%m%d-%H%M%S)"
mkdir -p "$RUN_DIR"
CSV="$RUN_DIR/results.csv"
echo "source,config,src_mb,out_mb,gain_pct,duration_s,encode_s,speed_x,thermal_before,thermal_after" > "$CSV"

thermal() { "$ADB" shell dumpsys thermalservice 2>/dev/null | sed -n 's/^Thermal Status: //p' | head -1; }

echo "Appareil : $("$ADB" shell getprop ro.product.model) / Android $("$ADB" shell getprop ro.build.version.release)" | tee "$RUN_DIR/device.txt"
"$ADB" shell mkdir -p "$DEV_DIR/out"
"$ADB" push "$BIN_DIR/ffmpeg" "$BIN_DIR/ffprobe" "$DEV_DIR/" >/dev/null
"$ADB" shell chmod 755 "$DEV_DIR/ffmpeg" "$DEV_DIR/ffprobe"

for src in "$@"; do
    name="$(basename "$src")"; name="${name%.*}"
    src_bytes="$("$ADB" shell stat -c %s "'$src'" | tr -d '\r')"
    dur="$("$ADB" shell "$DEV_DIR/ffprobe" -v error -show_entries format=duration -of csv=p=0 "'$src'" | tr -d '\r')"
    "$ADB" shell "$DEV_DIR/ffprobe" -v error -show_streams -show_format "'$src'" > "$RUN_DIR/$name.probe.txt"
    vcodec="$("$ADB" shell "$DEV_DIR/ffprobe" -v error -select_streams v:0 -show_entries stream=codec_name -of csv=p=0 "'$src'" | tr -d '\r')"
    for cfg in $CONFIGS; do
        [[ -n "${CFG_OUT[$cfg]:-}" ]] || { echo "Config inconnue : $cfg" >&2; continue; }
        out="$DEV_DIR/out/${name}__${cfg}.mp4"
        echo "→ $name / $cfg"
        in_opts="${CFG_IN[$cfg]:-}"; in_opts="${in_opts//HWDEC/${vcodec}_mediacodec}"
        th_before="$(thermal)"
        t0=$(date +%s.%N)
        "$ADB" shell "$DEV_DIR/ffmpeg -hide_banner -y -nostdin $in_opts -i '$src' \
            -map 0:v:0 -map 0:a:0? -map_metadata -1 ${CFG_OUT[$cfg]} -movflags +faststart '$out'" \
            > "$RUN_DIR/${name}__${cfg}.log" 2>&1 || { echo "   ÉCHEC (voir log)"; continue; }
        t1=$(date +%s.%N)
        th_after="$(thermal)"
        out_bytes="$("$ADB" shell stat -c %s "'$out'" | tr -d '\r')"
        awk -v n="$name" -v c="$cfg" -v sb="$src_bytes" -v ob="$out_bytes" -v d="$dur" \
            -v t0="$t0" -v t1="$t1" -v tb="$th_before" -v ta="$th_after" 'BEGIN {
                e = t1 - t0;
                printf "%s,%s,%.1f,%.2f,%.1f,%.1f,%.1f,%.2f,%s,%s\n",
                    n, c, sb/1e6, ob/1e6, 100*(1-ob/sb), d, e, d/e, tb, ta }' | tee -a "$CSV"
        if [[ "${PULL:-0}" == 1 ]]; then "$ADB" pull "$out" "$RUN_DIR/" >/dev/null; fi
    done
done

echo; column -s, -t "$CSV"
echo; echo "Résultats : $RUN_DIR"
