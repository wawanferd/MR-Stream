#!/usr/bin/env bash
# Siapkan film untuk Cloudflare R2 (opsi 3), karena R2 tidak bisa mengonversi sendiri.
#
#   tools/prepare-video.sh [--variants 720p,480p] "Film Saya (2024).mkv" [folder-output]
#
# Hasil:
#   - <nama>.mp4   video H.264/HEVC asli (tanpa encode ulang kalau bisa) + audio AAC,
#                  dengan "faststart" supaya bisa langsung diputar & di-seek dari R2.
#   - <nama>.<bahasa>.srt  subtitle teks yang ada di dalam file (kalau ada).
#   - <nama>.720p.mp4 dst. (dengan --variants) versi lebih kecil untuk pilihan
#                  kualitas di aplikasi, misalnya saat menonton pakai data seluler.
set -euo pipefail

variants=""
if [[ "${1:-}" == "--variants" ]]; then
  variants="${2:-}"
  shift 2
fi

if [[ $# -lt 1 ]]; then
  echo "Pakai: $0 [--variants 1080p,720p,480p] <file-video> [folder-output]" >&2
  exit 1
fi

input="$1"
outdir="${2:-$(dirname "$input")}"
mkdir -p "$outdir"
name="$(basename "${input%.*}")"
output="$outdir/$name.mp4"

# tr -d '\r': ffprobe di Windows (Git Bash) menulis akhir baris CRLF.
probe() {
  ffprobe -v error -select_streams "$1" -show_entries stream="$2" -of csv=p=0 "$input" | tr -d '\r' | head -n1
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
done < <(ffprobe -v error -select_streams s -show_entries stream=index,codec_name:stream_tags=language -of csv=p=0 "$input" | tr -d '\r')

# Versi kualitas lebih rendah: H.264 + AAC stereo, bitrate dibatasi supaya hemat kuota.
for variant in ${variants//,/ }; do
  case "$variant" in
    1080p) height=1080 maxrate=10M ;;
    720p) height=720 maxrate=4M ;;
    480p) height=480 maxrate=1500k ;;
    *) echo "Lewati varian tidak dikenal: $variant (pilih 1080p, 720p, 480p)" >&2; continue ;;
  esac
  target="$outdir/$name.$variant.mp4"
  echo "Membuat $variant -> $target"
  ffmpeg -nostdin -hide_banner -loglevel error -stats -y -i "$input" -map 0:v:0 -map "0:a:0?" \
    -vf "scale=-2:'min($height,ih)'" -c:v libx264 -preset medium -crf 23 -pix_fmt yuv420p \
    -maxrate "$maxrate" -bufsize "$((${maxrate//[!0-9]/} * 2))${maxrate//[0-9]/}" \
    -c:a aac -b:a 128k -ac 2 -movflags +faststart "$target"
done

echo "Selesai. Upload ke R2, contoh dengan rclone:"
echo "  rclone copy \"$outdir\" r2:NAMA-BUCKET/film --include \"$name.*\""
