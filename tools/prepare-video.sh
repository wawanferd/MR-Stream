#!/usr/bin/env bash
# Siapkan film untuk Cloudflare R2 (opsi 3), karena R2 tidak bisa mengonversi sendiri.
#
#   tools/prepare-video.sh "Film Saya (2024).mkv" [folder-output]
#
# Hasil:
#   - <nama>.mp4   video H.264/HEVC asli (tanpa encode ulang kalau bisa) + audio AAC,
#                  dengan "faststart" supaya bisa langsung diputar & di-seek dari R2.
#   - <nama>.<bahasa>.srt  subtitle teks yang ada di dalam file (kalau ada).
set -euo pipefail

if [[ $# -lt 1 ]]; then
  echo "Pakai: $0 <file-video> [folder-output]" >&2
  exit 1
fi

input="$1"
outdir="${2:-$(dirname "$input")}"
mkdir -p "$outdir"
name="$(basename "${input%.*}")"
output="$outdir/$name.mp4"

probe() {
  ffprobe -v error -select_streams "$1" -show_entries stream="$2" -of csv=p=0 "$input" | head -n1
}

vcodec="$(probe v:0 codec_name)"
acodec="$(probe a:0 codec_name || true)"

case "$vcodec" in
  h264) vargs=(-c:v copy) ;;
  hevc) vargs=(-c:v copy -tag:v hvc1) ;;
  *)
    echo "Video $vcodec bukan H.264/HEVC, encode ulang ke H.264 (lama)..." >&2
    vargs=(-c:v libx264 -preset slow -crf 20 -pix_fmt yuv420p)
    ;;
esac

if [[ "$acodec" == "aac" ]]; then
  aargs=(-c:a copy)
else
  # AC3/DTS/TrueHD tidak didukung semua HP; ubah ke AAC stereo.
  aargs=(-c:a aac -b:a 192k -ac 2)
fi

echo "Video: $vcodec, Audio: ${acodec:-tidak ada} -> $output"
ffmpeg -hide_banner -y -i "$input" -map 0:v:0 -map "0:a:0?" "${vargs[@]}" "${aargs[@]}" \
  -movflags +faststart "$output"

# Ekstrak subtitle teks (SRT/ASS/WebVTT). Subtitle gambar (PGS/VobSub) dilewati.
index=0
while IFS=, read -r stream_index codec lang; do
  case "$codec" in
    subrip | ass | ssa | webvtt | mov_text)
      tag="${lang:-sub$index}"
      echo "Subtitle #$stream_index ($codec, $tag) -> $outdir/$name.$tag.srt"
      ffmpeg -nostdin -hide_banner -loglevel error -y -i "$input" -map "0:$stream_index" -c:s srt "$outdir/$name.$tag.srt" || true
      ;;
    *) echo "Lewati subtitle #$stream_index ($codec): bukan teks" >&2 ;;
  esac
  index=$((index + 1))
done < <(ffprobe -v error -select_streams s -show_entries stream=index,codec_name:stream_tags=language -of csv=p=0 "$input")

echo "Selesai. Upload ke R2, contoh dengan rclone:"
echo "  rclone copy \"$outdir\" r2:NAMA-BUCKET/film --include \"$name.*\""
