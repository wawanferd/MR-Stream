# MR Stream: nonton bareng, detik yang sama

> 📘 **Baru mulai?** Baca **[PANDUAN.md](PANDUAN.md)**: setup dari awal sampai nonton bareng dalam satu dokumen.

Aplikasi Android untuk menonton film koleksi sendiri bersama pasangan atau teman dekat.
Posisi film di semua HP sama. Kalau host di 1:25, semua orang juga di 1:25.
Play, pause, dan geser (seek) berlaku untuk semua orang di room.

- **Room privat**: setiap room punya kode 6 karakter dan password.
- **Sumber film**:
  - **Opsi 2, Jellyfin di mini PC rumah**: film `.mp4/.mkv/.mov` diputar langsung. Kalau codec-nya tidak didukung HP, Jellyfin mengonversinya otomatis.
  - **Opsi 3, Cloudflare R2**: film disimpan di cloud dan diputar lewat link sementara (*presigned URL*).
- **Menunggu yang buffering**: kalau satu HP masih memuat, semua otomatis menunggu lalu lanjut bersama.
- **Extension ala CloudStream**: tambah sumber film baru lewat repository extension (`repo.json` → `plugins.json`).
  Extension berjalan di server mini PC, jadi otomatis dipakai semua HP di room. Bawaan: **Internet Archive** (film dan serial klasik domain publik).
  Lihat [docs/EXTENSIONS.md](docs/EXTENSIONS.md).
- **Pilihan kualitas per HP** (Asli / 1080p / 720p / 480p): misalnya kamu di WiFi rumah pakai *Asli*, pasangan pakai data seluler di *720p*. Posisi film tetap sama untuk semua.

## Arsitektur

```
                    ┌──────────────── mini PC (Docker) ────────────────┐
  HP host  ──WS───▶ │  mr-stream server :8080  ──API──▶  Jellyfin :8096 │ ◀── folder film
  HP teman ──WS───▶ │  (room, password, jam,          (transcode bila   │
                    │   status play/pause)             perlu)           │
                    └──────────────────────────────────────────────────┘
       │  video (opsi 2): langsung dari Jellyfin, lewat Tailscale
       │  video (opsi 3): langsung dari Cloudflare R2 (HTTPS)
```

Server sync **tidak pernah mengirim video**. Dia hanya menyimpan status room
(`playing`, `position`, `updatedAt`) dan membagikan link film ke anggota room.
Setiap HP memutar videonya sendiri, lalu terus mencocokkan posisinya dengan room:

1. **Menyamakan jam**: HP mengirim ping ke server. Dari ping dengan *round trip* tercepat, HP menghitung selisih jamnya dengan jam server, mirip cara kerja NTP.
2. **Posisi target**: `position + (jamServer - updatedAt)` selama film berjalan.
3. **Koreksi**:
   - Selisih di atas 1 detik: langsung seek.
   - Selisih 120 ms sampai 1 detik: kecepatan putar diubah sedikit (maksimal ±8%) sampai pas lagi, supaya tidak terasa "lompat".
4. **Buffering**: HP yang macet lebih dari 0,6 detik melapor ke server, lalu room berhenti sebentar dan lanjut bersama.
   Kalau satu HP macet lebih dari 30 detik, room tidak menunggunya lagi.

## Isi repo

| Folder | Isi |
|---|---|
| `android/` | Aplikasi Android (Kotlin, Jetpack Compose, Media3 ExoPlayer) |
| `server/` | Server sync (Node.js + WebSocket), sumber Jellyfin & R2 |
| `extensions/` | Repository extension bawaan (`repo.json`, `plugins.json`, `internet-archive.js`) |
| `deploy/` | `docker-compose.yml` untuk mini PC Linux (Jellyfin + server) |
| `windows/` | Skrip mini PC Windows: tes server, autostart + firewall, update |
| `tools/prepare-video.sh` | Konversi film supaya siap diunggah ke R2 |
| `docs/DESIGN.md` | Referensi desain UI (Dribbble) & token warna |

---

## 1. Setup mini PC

> **Mini PC pakai Windows?** Ikuti **[PANDUAN.md](PANDUAN.md)**: panduan lengkap langkah demi langkah dari nol sampai nonton bareng, tanpa Docker.
> Bagian di bawah ini untuk mini PC **Linux** dengan Docker.

Yang dibutuhkan: Linux (Ubuntu/Debian), Docker + Docker Compose, dan Tailscale.

```bash
git clone https://github.com/wawanferd/MR-Stream.git
cd MR-Stream/deploy
cp .env.example .env
nano .env        # isi ACCESS_CODE, MOVIES_DIR, JELLYFIN_*, (R2_* opsional)
docker compose up -d
```

### Jellyfin (sekali saja)
1. Buka `http://IP-MINI-PC:8096` dari browser, ikuti wizard, lalu buat akun **admin**.
2. Tambahkan library **Movies** dengan folder `/media/movies`.
3. **Dashboard → Users → +**: buat user khusus, misalnya `nobar`.
   - Di tab *Access*, beri akses **hanya** ke library Movies.
   - Jangan jadikan administrator.
   - Masukkan username dan password user ini ke `JELLYFIN_USERNAME` dan `JELLYFIN_PASSWORD` di `.env`.
4. *(Opsional)* Kalau mini PC memakai Intel dengan iGPU, buka komentar `devices: /dev/dri` di `docker-compose.yml`, lalu aktifkan **Dashboard → Playback → Hardware acceleration: Intel QuickSync (QSV)**. Proses transcode jadi jauh lebih ringan.
5. Setelah `.env` diubah, jalankan `docker compose up -d` lagi.

Cek server: `curl http://localhost:8080/api/health` → `{"ok":true,"sources":["jf"]...}`

### Tailscale (supaya bisa diakses dari luar rumah)
Jellyfin dan server sync berjalan di rumah. Supaya HP bisa menjangkaunya dari mana saja tanpa membuka port router (juga aman untuk jaringan CGNAT), gunakan **Tailscale**:

1. Install Tailscale di mini PC: `curl -fsSL https://tailscale.com/install.sh | sh && sudo tailscale up`
2. Install aplikasi Tailscale di HP kamu, lalu login dengan akun yang sama.
3. Untuk pasangan atau teman: di admin console Tailscale, buka mesin mini PC → **Share** → kirim undangan. Mereka login Tailscale dengan akun mereka sendiri (gratis).
4. Pakai nama MagicDNS mini PC (misalnya `minipc`) atau IP `100.x.y.z`:
   - di `.env`: `JELLYFIN_PUBLIC_URL=http://minipc:8096`
   - di aplikasi: alamat server `minipc:8080`

> Lalu lintas lewat Tailscale sudah dienkripsi (WireGuard), jadi `http://` di dalam jaringan Tailscale tetap aman.

> **Tanpa Tailscale di HP:** kalau film hanya dari extension atau R2, server sync bisa dibuka lewat domain sendiri dengan Cloudflare Tunnel
> (`HOST=127.0.0.1`, `TRUST_PROXY=cloudflare`, dan di aplikasi alamat `nonton.domainmu`). Langkahnya ada di [PANDUAN.md Bagian H](PANDUAN.md#bagian-h-tanpa-tailscale-pakai-domain-sendiri-lewat-cloudflare-opsional).

## 2. (Opsional) Cloudflare R2, opsi 3

R2 cocok untuk film yang ingin ditonton tanpa bergantung pada mini PC atau upload internet rumah.
R2 **tidak memungut biaya bandwidth keluar**. Yang dibayar hanya penyimpanan (ada kuota gratis 10 GB).

1. Di Cloudflare dashboard → R2, buat bucket (misalnya `mr-stream`). Biarkan **privat**.
2. Buka **R2 → Manage API tokens → Create API token**, pilih izin **Object Read only** untuk bucket itu.
3. Isi `R2_BUCKET`, `R2_ACCOUNT_ID`, `R2_ACCESS_KEY_ID`, dan `R2_SECRET_ACCESS_KEY` di `.env`, lalu jalankan `docker compose up -d`.
4. Siapkan dan unggah film. R2 tidak bisa mengonversi sendiri, jadi konversi dulu:
   ```bash
   tools/prepare-video.sh "Film Saya (2024).mkv" siap-upload/
   # atau sekalian buat versi kecil untuk pilihan kualitas:
   tools/prepare-video.sh --variants 720p,480p "Film Saya (2024).mkv" siap-upload/
   rclone copy siap-upload/ r2:mr-stream/film/
   ```
   Skrip ini mempertahankan video H.264/HEVC tanpa encode ulang, mengubah audio AC3/DTS ke AAC, dan mengekstrak subtitle teks ke `.srt`.
   - Subtitle `Judul.id.srt` dan poster `Judul.jpg` yang diletakkan di samping filmnya akan otomatis terbaca.
   - Versi `Judul.720p.mp4` / `Judul.480p.mp4` muncul sebagai pilihan kualitas, bukan film terpisah.

## 3. Install aplikasi

**Cara termudah**: buka tab **Actions** di GitHub → run **Build** terbaru → unduh artifact `mr-stream-debug-apk`, ekstrak, lalu install `app-debug.apk` di HP.
Izinkan "Install dari sumber tidak dikenal" kalau diminta.

**Atau build sendiri**: buka folder `android/` di Android Studio, lalu klik Run.

## 4. Cara pakai

1. Aplikasi sudah membawa alamat server bawaan (`MRSTREAM_SERVER_URL` di `android/gradle.properties`, atau variabel GitHub Actions dengan nama yang sama).
   Yang membuat room cukup mengisi *kode akses server* di **Pengaturan** (⚙). Alamat dan nama bisa diganti di sana juga.
2. **Buat room**: buat password, lalu bagikan kode room (tombol share) dan password ke pasangan atau teman.
3. Mereka memilih **Gabung**, lalu memasukkan kode dan password.
   Mau nonton sendiri? Pilih tab **Sendiri**: room privat yang tidak bisa dimasuki orang lain.
4. Host menekan **Pilih film**. Play, pause, dan geser dari siapa pun akan berlaku untuk semua orang.
5. Putar HP ke posisi miring atau tekan tombol fullscreen untuk layar penuh.
6. Tekan **Kualitas** di bawah judul film (atau di pojok kanan atas saat layar penuh) untuk mengganti kualitas **di HP kamu saja**.
   Kalau film sering tersendat, aplikasi akan menawarkan untuk menurunkan kualitas.

### Pilihan kualitas

| Pilihan | Batas | Kuota kira-kira | Dari Jellyfin | Dari R2 |
|---|---|---|---|---|
| Asli | – | sesuai file | file diputar apa adanya | file utama |
| 1080p | 10 Mbps, lebar ≤ 1920 | ±4,5 GB/jam | dikonversi kalau file lebih besar | `Judul.1080p.mp4` |
| 720p | 4 Mbps, lebar ≤ 1280 | ±1,8 GB/jam | dikonversi | `Judul.720p.mp4` |
| 480p | 1,5 Mbps, lebar ≤ 854 | ±0,7 GB/jam | dikonversi | `Judul.480p.mp4` |

Untuk Jellyfin, memilih kualitas di bawah *Asli* berarti mini PC meng-encode ulang **video**. Proses ini jauh lebih berat daripada hanya mengonversi audio,
jadi sangat disarankan mengaktifkan *hardware acceleration* (lihat langkah 4 di setup Jellyfin).
Untuk R2, hanya kualitas yang versinya sudah diunggah yang muncul di daftar.

## Catatan codec (POCO X6 Pro 5G & POCO X5 Pro 5G)

| | Didukung langsung | Dikonversi Jellyfin / `prepare-video.sh` |
|---|---|---|
| Video | H.264, HEVC/H.265 (termasuk 10-bit), VP9 | AV1 (X5 Pro tidak punya decoder AV1 hardware), MPEG-2, VC-1 |
| Audio | AAC, MP3, Opus, FLAC, Vorbis | AC3, E-AC3, DTS, TrueHD → AAC stereo |
| Container | MP4, MKV, MOV, WebM | – |
| Subtitle | SRT, ASS/SSA, WebVTT | PGS/VobSub (gambar) tidak ditampilkan agar video tidak perlu di-encode ulang |

Pada kebanyakan film `.mkv`, yang perlu dikonversi hanya **audio**-nya. Proses ini ringan untuk mini PC.
Kalau upload internet rumah kecil, turunkan `JELLYFIN_MAX_BITRATE` (misalnya `15000000`) agar Jellyfin menurunkan kualitas.

## Keamanan

- Password room disimpan sebagai hash (scrypt).
- Percobaan password atau kode akses yang salah dibatasi per IP.
- Kode room yang tidak ada dan password yang salah memberikan pesan error yang sama, sehingga kode room tidak bisa ditebak-tebak.
- Daftar film dan pembuatan room memerlukan `ACCESS_CODE`.
- Anggota room hanya menerima link film yang sedang diputar.
- Link R2 hanya berlaku 12 jam (`R2_URL_TTL_SECONDS`).
- Link Jellyfin memakai token milik user `nobar` yang aksesnya terbatas. Karena itu, jangan pakai akun admin.
- Aplikasi ini dibuat untuk menonton bersama secara **privat** dengan orang terdekat.
  Film yang dibeli biasanya berlisensi untuk penggunaan pribadi, jadi jangan buat room publik atau membagikan link film.

## Pengembangan

```bash
cd server && npm install && npm test          # server + test protokol
ACCESS_CODE=rahasia123 JELLYFIN_URL=... npm start

cd android && ./gradlew testDebugUnitTest assembleDebug
```

### Protokol WebSocket (`/ws`)

| Dari HP | Arti |
|---|---|
| `{type:"create", accessCode, password, name, solo?}` | Buat room, pengirim menjadi host. `solo: true` = nonton sendiri, hanya pengirim yang bisa (kembali) masuk |
| `{type:"join", roomId, password, name, hostToken?}` | Masuk room. `hostToken` dipakai untuk kembali sebagai host setelah koneksi putus |
| `{type:"ping", id, clientTime}` | Sinkronisasi jam |
| `{type:"setMedia", mediaId}` | Host memilih film |
| `{type:"shareMedia", media:{title, url, kind, headers?, referer?, subtitles?, source?}}` | Host (aplikasi MR-Stream versi fork CloudStream) membagikan link dari extension di HP-nya. `kind`: `progressive`, `hls`, atau `dash`. `source` (`apiName`, `data`) dipakai anggota untuk mencari ulang lewat extension sendiri kalau link host tidak bisa diputar |
| `{type:"control", action:"play"\|"pause"\|"seek", position}` | Kontrol pemutaran |
| `{type:"status", buffering}` | Lapor sedang memuat atau sudah siap |
| `{type:"setQuality", quality}` | Ganti kualitas untuk HP ini saja (`original`, `1080p`, `720p`, `480p`). Juga bisa dikirim di `create`/`join` |

| Dari server | Arti |
|---|---|
| `joined` | Berhasil masuk (`roomId`, `isHost`, `hostToken`, `solo`) |
| `state` | `{playing, paused, position, updatedAt, waitingFor}` |
| `media` | Film dan link khusus untuk HP ini (`url`, `kind`, `subtitles`, `quality`, `qualities`) |
| `members` | Daftar penonton dan status buffering mereka |
| `pong` / `error` | Balasan ping, pesan error |
