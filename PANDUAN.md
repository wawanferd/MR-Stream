# Panduan Lengkap MR Stream: dari Nol sampai Nonton Bareng

Panduan ini membawa kamu dari **mini PC Windows yang masih kosong** sampai **kamu dan pasangan nonton film yang sama, di detik yang sama**, masing-masing dari HP sendiri dan dari mana saja.

Ikuti urutannya dari atas ke bawah. Perkiraan waktu: **±1 jam**, sebagian besar untuk instalasi dan Jellyfin membaca koleksi film.

---

## Daftar isi

- [0. Gambaran & persiapan](#0-gambaran--persiapan)
- **Bagian A: Mini PC** (sekali saja)
  - [A1. Windows selalu menyala](#a1-windows-selalu-menyala)
  - [A2. Tailscale (jaringan privat)](#a2-tailscale-jaringan-privat)
  - [A3. Jellyfin (perpustakaan film)](#a3-jellyfin-perpustakaan-film)
  - [A4. Server MR-Stream](#a4-server-mr-stream)
- **Bagian B: HP kamu**
  - [B1. Tailscale di HP & tes koneksi](#b1-tailscale-di-hp--tes-koneksi)
  - [B2. Pasang aplikasi MR Stream](#b2-pasang-aplikasi-mr-stream)
- [Bagian C: Ajak pasangan / teman](#bagian-c-ajak-pasangan--teman)
- [Bagian D: Nonton bareng](#bagian-d-nonton-bareng-)
- [Bagian E: Extension, sumber film tambahan (opsional)](#bagian-e-extension-sumber-film-tambahan-opsional)
- [Bagian F: Film di Cloudflare R2 (opsional)](#bagian-f-film-di-cloudflare-r2-opsional)
- [Bagian G: Perawatan](#bagian-g-perawatan)
- [Bagian H: Tanpa Tailscale, pakai domain sendiri lewat Cloudflare (opsional)](#bagian-h-tanpa-tailscale-pakai-domain-sendiri-lewat-cloudflare-opsional)
- [Kalau ada masalah](#kalau-ada-masalah)
- [Lampiran: catatan yang perlu disimpan](#lampiran-catatan-yang-perlu-disimpan)

---

## 0. Gambaran & persiapan

### Hasil akhirnya

```
              RUMAH: mini PC Windows                              DI MANA SAJA
┌────────────────────────────────────────────────┐
│  Jellyfin (port 8096)  ◀── folder D:\Film      │     Tailscale      ┌──────────────┐
│      ▲                                         │◀══════════════════▶│ HP kamu      │
│      │                                         │ (jaringan privat   │ (host)       │
│  Server MR-Stream (port 8080)                  │  terenkripsi)      ├──────────────┤
│  room + password, sinkron play/pause/posisi,   │◀══════════════════▶│ HP pasangan  │
│  extension (mis. Internet Archive)             │                    │              │
└────────────────────────────────────────────────┘                    └──────────────┘
```

| Komponen | Tugasnya |
|---|---|
| **Jellyfin** | Menyimpan dan mengalirkan filmmu. Kalau formatnya tidak cocok untuk HP, Jellyfin mengonversinya otomatis |
| **Server MR-Stream** | Mengatur room dan password, menyamakan play/pause/posisi semua HP, dan menjalankan extension |
| **Tailscale** | Menghubungkan HP ke mini PC dari mana saja, tanpa membuka port router. Tetap bekerja walaupun internet rumah memakai CGNAT |
| **Aplikasi MR Stream** | Pemutar video di HP yang mengikuti posisi room |

### Yang perlu disiapkan

| | Keterangan |
|---|---|
| Mini PC | Windows 10/11 64-bit. Sebaiknya terhubung dengan **kabel LAN** |
| Film | File `.mp4` / `.mkv` / `.mov` milikmu, dikumpulkan di satu folder, misalnya `D:\Film` |
| Akun | **GitHub** (repo MR-Stream bersifat privat, dipakai untuk mengunduh kode dan APK) dan **Tailscale** (gratis, bisa login dengan akun Google) |
| HP | POCO X6 Pro / X5 Pro, atau Android 8 ke atas. Untuk kamu dan pasangan |

> **Mengetik perintah di mana?** Hampir semua perintah diketik di **Terminal (Admin)**.
> Caranya: klik kanan tombol **Start**, pilih **Terminal (Admin)** (di Windows 10 namanya *Windows PowerShell (Admin)*), lalu klik **Yes**.

> **Tidak mau memasang Tailscale di HP?** Kalau film diambil dari **extension** atau **Cloudflare R2**, HP bisa terhubung lewat domainmu sendiri (misalnya `nonton.mrstream.my.id`) memakai Cloudflare Tunnel. Lihat [Bagian H](#bagian-h-tanpa-tailscale-pakai-domain-sendiri-lewat-cloudflare-opsional).

> Siapkan catatan (lihat [Lampiran](#lampiran-catatan-yang-perlu-disimpan)). Selama setup kamu akan mendapat beberapa alamat dan password yang perlu disimpan.

---

# Bagian A: Mini PC

## A1. Windows selalu menyala

Mini PC harus selalu menyala supaya film bisa diputar kapan saja.

1. **Matikan sleep** saat tersambung listrik. Di Terminal (Admin):
   ```powershell
   powercfg /change standby-timeout-ac 0
   powercfg /change hibernate-timeout-ac 0
   ```
   Lewat menu: **Settings → System → Power** → *When plugged in, put my device to sleep after* → **Never**.
2. **Supaya Windows Update tidak restart saat kamu menonton**: **Settings → Windows Update → Advanced options → Active hours**, lalu atur jamnya, misalnya 08:00–24:00.
3. *(Disarankan)* **Menyala sendiri setelah mati listrik**:
   - Masuk BIOS dengan menekan `Del` atau `F2` saat mini PC baru menyala.
   - Cari **Restore on AC Power Loss** (atau *After Power Failure*), lalu pilih **Power On**.
   - Semua komponen di panduan ini akan menyala otomatis tanpa perlu login Windows.
4. **Rapikan folder film** supaya Jellyfin mudah mengenali judul dan poster:
   ```
   D:\Film\
     Dune (2021)\
       Dune (2021).mkv
       Dune (2021).id.srt        ← subtitle (opsional)
     Interstellar (2014)\
       Interstellar (2014).mp4
   ```
   > Simpan film **di luar** `C:\Users\...`, misalnya `D:\Film` atau `C:\Film`. Jellyfin yang berjalan sebagai *service* kadang tidak punya izin membaca folder milik user.

## A2. Tailscale (jaringan privat)

1. Unduh dan pasang dari **https://tailscale.com/download/windows**.
2. Klik ikon Tailscale di taskbar (pojok kanan bawah, dekat jam), pilih **Log in**, lalu login di browser.
3. Klik ikon Tailscale lagi, buka **Preferences**, lalu centang **Run unattended**.
   Dengan ini Tailscale tetap jalan walaupun belum ada yang login ke Windows.
4. Buka **https://login.tailscale.com/admin/machines**.
   - Di baris mini PC, klik **⋯** lalu **Disable key expiry**.
   - Tanpa ini, mini PC harus login ulang ke Tailscale setiap ±6 bulan.
5. **Catat IP Tailscale mini PC.** Bentuknya `100.x.y.z`, terlihat saat mengklik ikon Tailscale. Bisa juga lewat Terminal:
   ```powershell
   tailscale ip -4
   ```
   > Di sisa panduan, **`100.x.y.z` = IP mini PC kamu**. Ganti dengan angka aslinya.

## A3. Jellyfin (perpustakaan film)

### Instal
1. Unduh **Jellyfin Server untuk Windows (x64)** dari **https://jellyfin.org/downloads/windows**, lalu jalankan installer.
   - Kalau ada pilihan jenis instalasi, pilih **Install as a Service**, supaya Jellyfin jalan tanpa perlu login.
   - Kalau ditanya akun service, pilih **Local System** supaya Jellyfin bisa membaca folder film di drive mana pun.
2. Buka **http://localhost:8096** di browser mini PC.

### Wizard pertama kali
1. Pilih bahasa, lalu buat **akun admin**. Ini untukmu sendiri, simpan password-nya.
2. **Add Media Library**:
   - *Content type*: **Movies**
   - *Folders*: klik **+**, lalu pilih `D:\Film`
   - Bahasa metadata: Indonesian atau English
   - Klik **OK**
3. Bagian *Remote access*: biarkan **Allow remote connections** tercentang.
4. Klik **Finish**, lalu login sebagai admin.
5. Tunggu sampai poster film mulai muncul di halaman Home. Proses pemindaian bisa beberapa menit.

### Buat user khusus `nobar` (wajib)
Server MR-Stream **jangan** memakai akun admin. Buat user yang aksesnya terbatas:
1. Klik ikon profil (kanan atas), lalu **Dashboard → Users → +** (Add User).
2. Isi username **`nobar`** dan sebuah password, lalu catat.
3. Di bagian *Library access*:
   - Hilangkan centang **Enable access to all libraries**.
   - Centang hanya **Movies**.
   - Klik **Save**.
4. Buka user `nobar`, masuk tab **Profile**. Pastikan opsi *Allow media playback*, termasuk yang menyebut *transcoding*, tetap **tercentang** (biasanya sudah tercentang secara default).

### Hardware acceleration (sangat disarankan)
Fitur ini membuat konversi video jauh lebih ringan, misalnya saat pasangan memilih kualitas 720p.
1. Cek GPU mini PC: **Task Manager → Performance → GPU 0**.
2. Buka Jellyfin **Dashboard → Playback → Transcoding**, lalu pilih *Hardware acceleration*:
   | GPU mini PC | Pilih |
   |---|---|
   | Intel UHD / Iris / Arc (paling umum) | **Intel QuickSync (QSV)** |
   | AMD Radeon | **AMD AMF** |
   | NVIDIA | **Nvidia NVENC** |
3. Centang decoding **H264**, **HEVC**, dan **VP9** (kalau ada), serta **Enable hardware encoding**.
4. Klik **Save**.

## A4. Server MR-Stream

### Pasang Node.js & Git
Di Terminal (Admin):
```powershell
winget install OpenJS.NodeJS.LTS
winget install Git.Git
```
**Tutup Terminal, lalu buka lagi Terminal (Admin).** Cek dengan `node --version`. Hasilnya harus `v20` atau lebih baru.

### Unduh kode
```powershell
git clone https://github.com/wawanferd/MR-Stream.git C:\MR-Stream
cd C:\MR-Stream
```
Karena repo-nya privat, akan muncul jendela login GitHub. Login saja.

### Isi konfigurasi
```powershell
copy server\.env.example server\.env
notepad server\.env
```
Ubah baris-baris ini, lalu simpan (Ctrl+S):

| Baris | Isi dengan |
|---|---|
| `ACCESS_CODE=` | Kode rahasiamu, minimal 8 karakter, misalnya `KopiSenja2026`. **Hanya untuk kamu**, yang membuat room dan memasang extension |
| `JELLYFIN_USERNAME=` | `nobar` |
| `JELLYFIN_PASSWORD=` | Password user `nobar` |
| `JELLYFIN_PUBLIC_URL=` | `http://100.x.y.z:8096`, pakai IP Tailscale dari A2 |

Baris lain biarkan saja. Bagian R2 boleh kosong (lihat [Bagian F](#bagian-f-film-di-cloudflare-r2-opsional)).

### Coba jalankan
1. Klik dua kali **`C:\MR-Stream\windows\start-server.cmd`**. Jendela hitam akan muncul dan menampilkan:
   ```
   MR-Stream server listening on :8080 (sources: jf, ext)
   ```
2. Buka **http://localhost:8080/api/health** di browser. Hasilnya harus berisi `"ok":true` dan `"jf"` di bagian `sources`.
3. **Tutup jendela hitam itu** sebelum lanjut.

### Jalankan otomatis setiap Windows menyala
Di Terminal (Admin):
```powershell
cd C:\MR-Stream
powershell -ExecutionPolicy Bypass -File windows\install-autostart.ps1
```
Skrip ini melakukan beberapa hal:
- Mendaftarkan server agar jalan saat Windows menyala, tanpa perlu login. Kalau server mati, akan di-restart otomatis.
- Membuka firewall untuk port 8080 dan 8096, **hanya untuk perangkat di Tailscale**.
- Menyalakan server, mengeceknya, lalu menampilkan:
  ```
  BERHASIL. Server MR-Stream jalan di port 8080. Sumber film: jf, ext
  Alamat server untuk aplikasi di HP:  100.x.y.z:8080
  ```
  **Catat alamat itu.**

> ✅ **Bagian mini PC selesai.** Mulai sekarang mini PC cukup dibiarkan menyala.

---

# Bagian B: HP kamu

## B1. Tailscale di HP & tes koneksi

1. Pasang aplikasi **Tailscale** dari Play Store, lalu login dengan **akun yang sama** seperti di mini PC. Aktifkan sakelarnya. Ikon kunci akan muncul di status bar.
2. Buka Chrome di HP dan cek dua alamat ini:
   - **`http://100.x.y.z:8080/api/health`** → harus muncul `"ok":true`
   - **`http://100.x.y.z:8096`** → harus muncul halaman login Jellyfin

Kalau keduanya terbuka, jaringanmu sudah beres. Kalau tidak, lihat [Kalau ada masalah](#kalau-ada-masalah).

## B2. Pasang aplikasi MR Stream

1. Buka **https://github.com/wawanferd/MR-Stream/actions** (login GitHub dulu).
2. Klik run **Build** paling atas yang bercentang hijau. Di bagian *Artifacts* paling bawah, unduh **mr-stream-debug-apk**.
3. Hasilnya file `.zip`. Ekstrak dengan aplikasi **File Manager** di HP, lalu ketuk **app-debug.apk**.
   *(Kalau mengunduh dari PC, kirim file `app-debug.apk` ke HP, misalnya lewat WhatsApp/Telegram sebagai dokumen.)*
4. HyperOS akan meminta izin *Install unknown apps*. Izinkan.
   Kalau muncul pemindaian keamanan, pilih **Install anyway**.
5. Buka **MR Stream** dan isi **Pengaturan**:
   | Kolom | Isi |
   |---|---|
   | Alamat server | `100.x.y.z:8080` |
   | Nama kamu | Nama yang tampil di room |
   | Kode akses server | `ACCESS_CODE` dari A4. **Hanya di HP kamu** |

---

# Bagian C: Ajak pasangan / teman

Lakukan sekali untuk setiap orang.

1. **Bagikan akses mini PC lewat Tailscale**:
   - Buka **https://login.tailscale.com/admin/machines**.
   - Di baris mini PC, klik **⋯** lalu **Share...**, salin link undangan, dan kirim ke pasangan.
   - Pasangan memasang aplikasi Tailscale, membuka link undangan, lalu login dengan **akunnya sendiri** dan menerima undangan.
   - Mereka **hanya** bisa mengakses mini PC itu, bukan perangkatmu yang lain.
2. **Kirim file `app-debug.apk`** ke pasangan, misalnya lewat WhatsApp atau Telegram sebagai dokumen.
   Repo-nya privat, jadi mereka tidak bisa mengunduh sendiri dari GitHub. Mereka memasangnya seperti di B2.
3. Di aplikasi pasangan, isi **Pengaturan**:
   - Alamat server: `100.x.y.z:8080`, sama seperti punyamu.
   - Nama: nama mereka.
   - Kode akses server: **kosongkan**.
4. Sampaikan ke pasangan: **nyalakan Tailscale setiap kali mau nonton.**

---

# Bagian D: Nonton bareng 🎬

### Langkah nonton
1. **Kamu (host):** buka MR Stream → tab **Buat room** → isi password room, misalnya `popcorn` → **Buat room**.
2. Di atas layar muncul **kode room**, misalnya `K7M2QX`. Ketuk ikon **share** untuk mengirim kodenya.
   Kirim **password room secara terpisah**.
3. **Pasangan:** nyalakan Tailscale (tidak perlu kalau memakai Bagian H) → buka MR Stream → tab **Gabung** → masukkan kode dan password → **Gabung**.
4. Kalian akan saling melihat avatar di bagian **Penonton**:
   - 🟢 hijau = siap
   - 🟡 kuning = sedang memuat
   - 🔴 merah = macet
5. **Host:** ketuk **Pilih film** lalu pilih dari baris **Koleksi kamu** (film di mini PC).
6. Tunggu sampai semua avatar berwarna hijau, lalu tekan **▶ Play**. Film berjalan di kedua HP pada detik yang sama.

### Nonton sendiri
Mau nonton tanpa pasangan? Buka MR Stream → tab **Sendiri** → **Mulai nonton**. Daftar film langsung terbuka. Pilih film, dan semuanya sama seperti biasa (kualitas, subtitle, extension), hanya tanpa kode room dan password.
- Tidak ada orang lain yang bisa masuk, walaupun tahu kodenya.
- Butuh **kode akses server** di Pengaturan, sama seperti membuat room. Kalau pasangan juga ingin bisa nonton sendiri, beri dia `ACCESS_CODE`. Dengan kode itu dia juga bisa membuat room dan memasang extension.

### Yang perlu diketahui saat menonton
| | |
|---|---|
| **Kontrol bersama** | Play, pause, dan geser dari HP **siapa pun** berlaku untuk semua orang. Yang memilih film hanya host |
| **Menunggu bersama** | Kalau satu HP buffering, yang lain otomatis menunggu lalu lanjut bersama. HP yang macet lebih dari 30 detik tidak ditunggu lagi |
| **Layar penuh** | Miringkan HP, atau ketuk tombol fullscreen di player |
| **Subtitle** | Ketuk ikon **CC** di player |
| **Kualitas** | Ketuk **Kualitas: Asli** di bawah judul (atau pojok kanan atas saat layar penuh). Berlaku **hanya di HP itu** |
| **Saran otomatis** | Kalau film sering tersendat, aplikasi menawarkan untuk menurunkan kualitas |
| **Koneksi putus** | Aplikasi menyambung ulang sendiri dan kembali ke posisi room |
| **Ganti film** | Host ketuk **Ganti film**. Semua HP otomatis pindah ke film baru |

### Pilih kualitas sesuai koneksi
| Kualitas | Kuota kira-kira | Cocok untuk |
|---|---|---|
| **Asli** | sesuai file | WiFi cepat / di rumah |
| **1080p** | ±4,5 GB/jam | Internet cepat di luar rumah |
| **720p** | ±1,8 GB/jam | Data seluler 4G/5G |
| **480p** | ±0,7 GB/jam | Sinyal lemah / hemat kuota |

> **Upload internet rumah itu penting.** Kalau pasangan menonton dari luar rumah, film dikirim dari mini PC memakai *upload* internet rumahmu.
> Cek kecepatannya di speedtest.net dari mini PC.
> Kalau upload-nya di bawah ±20 Mbps, minta penonton dari luar rumah memilih 1080p atau 720p.

---

# Bagian E: Extension, sumber film tambahan (opsional)

Seperti CloudStream, MR Stream bisa ditambah sumber film lewat **extension**.
Extension dipasang **sekali di mini PC (oleh host)**, lalu langsung bisa dipakai semua orang di room.

1. Di aplikasi (HP host): **Pilih film** → ikon **🧩** di kanan atas.
2. Di *Repository → MR-Stream Bawaan*, tekan **Pasang** pada **Internet Archive**. Isinya film dan serial TV klasik domain publik, legal dan gratis.
3. Kembali ke **Pilih film**. Muncul baris baru: *Film Populer, Film Noir, Serial TV Klasik, Kartun*, dan lain-lain.
4. Ketuk poster untuk membuka detail:
   - **Film**: tekan **Putar di room**.
   - **Serial**: pilih season, lalu ketuk episode yang ingin diputar.
5. Untuk mencari, ketik judul lalu tekan **cari** di keyboard. Hasil dari koleksimu dan semua extension tampil bersama.

**Menambah repository lain**: tempel URL `repo.json` di kolom *Repository*, lalu tekan **Tambah**.

> ⚠️ Extension menjalankan kode di mini PC. **Pasang hanya dari repository yang kamu percaya**, dan pastikan kamu berhak menonton kontennya.
> Cara membuat extension sendiri ada di [docs/EXTENSIONS.md](docs/EXTENSIONS.md).

---

# Bagian F: Film di Cloudflare R2 (opsional)

R2 berguna kalau kamu ingin menonton tanpa bergantung pada mini PC atau upload internet rumah.
Film diunggah sekali ke cloud. Bandwidth keluar dari R2 gratis, yang dibayar hanya penyimpanan (10 GB pertama gratis).

### F1. Siapkan R2
1. Login **https://dash.cloudflare.com** lalu buka **R2 Object Storage**.
   Aktivasi R2 meminta metode pembayaran, walaupun pemakaiannya masih dalam kuota gratis.
2. **Create bucket**, misalnya dengan nama `mr-stream`. Biarkan **privat**.
3. Catat **Account ID** yang tertera di halaman R2.
4. Buka **Manage API tokens → Create API token**. Buat **dua token**:
   - **Token server**: izin *Object Read only*, khusus bucket `mr-stream`. Token ini dimasukkan ke `.env`.
   - **Token upload**: izin *Object Read & Write*. Hanya untuk rclone di PC, **jangan** dimasukkan ke `.env`.
5. Tambahkan ke `server\.env`, lalu jalankan ulang `windows\install-autostart.ps1`:
   ```
   R2_BUCKET=mr-stream
   R2_ACCOUNT_ID=<Account ID>
   R2_ACCESS_KEY_ID=<Access Key ID token server>
   R2_SECRET_ACCESS_KEY=<Secret token server>
   R2_PREFIX=film/
   ```

### F2. Siapkan & unggah film
1. Pasang alatnya (Terminal Admin), lalu tutup dan buka lagi Terminal:
   ```powershell
   winget install Gyan.FFmpeg
   winget install Rclone.Rclone
   ```
2. Atur rclone sekali. Jalankan `rclone config` lalu jawab:
   - `n` (new remote), nama **`r2`**
   - Storage: **s3**
   - Provider: **Cloudflare**
   - Isi *access key* dan *secret* dengan **token upload**
   - Endpoint: `https://<Account ID>.r2.cloudflarestorage.com`
   - Pertanyaan lain: tekan Enter
3. Buka **Git Bash** (cari di menu Start), lalu konversi filmnya:
   ```bash
   cd /c/MR-Stream
   tools/prepare-video.sh --variants 720p,480p "/d/Film/Dune (2021)/Dune (2021).mkv" /d/siap-upload
   ```
   Hasilnya: `Dune (2021).mp4` (asli, audio AAC), versi `.720p.mp4` dan `.480p.mp4`, serta subtitle `.srt` kalau ada.
4. Unggah ke R2 (Terminal biasa):
   ```powershell
   rclone copy D:\siap-upload r2:mr-stream/film/ --progress
   ```
5. Di aplikasi, buka **Pilih film** lalu ketuk ↻. Film R2 muncul dengan tanda **Cloud**.
   Kalau ingin ada poster, unggah juga gambar dengan nama yang sama, misalnya `Dune (2021).jpg`.

---

# Bagian G: Perawatan

| Keperluan | Caranya |
|---|---|
| **Update MR-Stream** | Terminal (Admin): `cd C:\MR-Stream` lalu `powershell -ExecutionPolicy Bypass -File windows\update.ps1`. Setelah itu unduh dan pasang APK terbaru di HP (B2), dan kirim juga ke pasangan |
| **Mengubah `.env`** | Simpan file, lalu jalankan ulang `windows\install-autostart.ps1` |
| **Menambah film** | Salin ke `D:\Film`. Jellyfin memindai otomatis, atau buka **Dashboard → Libraries → Scan All Libraries** |
| **Log server** | `C:\MR-Stream\server\logs\server.log`. Boleh dihapus kalau sudah besar |
| **Data extension** | `C:\MR-Stream\server\data\extensions`. Hapus folder ini untuk mereset semua extension |
| **Matikan autostart** | `powershell -ExecutionPolicy Bypass -File windows\install-autostart.ps1 -Uninstall` |
| **Ganti domain / alamat server** | Lihat [H7](#h7-mengganti-alamat-server-bawaan) |
| **Branch `main`** | Setelah pull request MR-Stream di-merge dan `main` dijadikan default branch di GitHub, jalankan sekali: `cd C:\MR-Stream`, `git fetch`, `git switch main`. Setelah itu `update.ps1` mengambil update dari `main` |

---

# Bagian H: Tanpa Tailscale, pakai domain sendiri lewat Cloudflare (opsional)

Dengan cara ini, **HP kamu dan pasangan tidak perlu memasang Tailscale.** Aplikasi cukup diisi alamat `nonton.mrstream.my.id`.
Mini PC membuat terowongan keluar ke Cloudflare (*Cloudflare Tunnel*), jadi kamu tetap **tidak perlu membuka port router**, dan cara ini tetap bekerja walaupun internet rumah memakai CGNAT.

```
 HP kamu / HP pasangan ──https──▶ Cloudflare ◀══ terowongan keluar ══ mini PC (cloudflared → server MR-Stream :8080)
          │
          └──── video langsung dari extension (archive.org, dll.) atau Cloudflare R2, tidak lewat mini PC
```

| Sumber film | Tanpa Tailscale di HP? |
|---|---|
| **Extension** (Bagian E) | ✅ Bisa |
| **Cloudflare R2** (Bagian F) | ✅ Bisa |
| **Jellyfin** di mini PC | ❌ Tidak. Video dari Jellyfin jangan dilewatkan Cloudflare Tunnel. Aturan Cloudflare (paket gratis) melarang streaming video lewat jalur ini, dan akunmu bisa dibatasi. Untuk film koleksi sendiri, unggah ke **R2**. Atau, kalau ingin tetap memakai Jellyfin, pertahankan Tailscale di HP (Bagian B1 & C) |

> Kalau belum mengikuti Bagian A–C, kamu boleh **melewati** A2 (Tailscale), A3 (Jellyfin), B1, dan langkah Tailscale di C.
> Kerjakan A1 dan A4, lalu lanjut ke sini.

## H1. Pindahkan DNS domain ke Cloudflare

Domain `mrstream.my.id` tetap terdaftar di penyedia tempat kamu membelinya. Yang dipindah hanya **pengelola DNS**-nya, lewat penggantian *nameserver*. Biayanya gratis.

1. Daftar atau login di **https://dash.cloudflare.com**.
2. Klik **Add a domain** (atau *Onboard a domain*), ketik **`mrstream.my.id`**, pilih **Quick scan for DNS records**, lalu klik **Continue**.
3. Pilih paket **Free**, lalu klik **Continue**. Daftar DNS yang ditemukan boleh dibiarkan, lalu klik **Continue** lagi.
4. Cloudflare menampilkan **2 nameserver**, misalnya `ada.ns.cloudflare.com` dan `kirk.ns.cloudflare.com`. **Salin keduanya.** Nama milikmu bisa berbeda.
5. Buka panel tempat kamu membeli domain (misalnya Niagahoster, Rumahweb, Domainesia, atau IDCloudHost), lalu:
   1. Pilih domain **mrstream.my.id**, lalu buka menu **Nameserver** (kadang disebut *Kelola DNS* atau *Ubah Nameserver*).
   2. Pilih **Gunakan nameserver sendiri / custom**.
   3. Isi **Nameserver 1** dan **2** dengan nameserver Cloudflare tadi. **Hapus** nameserver lain (NS 3, NS 4) kalau ada.
   4. Simpan.
   > Kalau di panel ada **DNSSEC** yang aktif, **matikan dulu**. Kalau tidak, domain tidak bisa dibuka setelah pindah ke Cloudflare.
   > Domain `.my.id` harus sudah **terverifikasi** (biasanya dengan KTP). Kalau penggantian nameserver ditolak, selesaikan verifikasinya dulu di penyedia domain.
6. Kembali ke Cloudflare, lalu klik **Check nameservers now**. Tunggu sampai muncul status **Active**. Biasanya butuh 5–60 menit, paling lama 24 jam. Cloudflare juga mengirim email saat domainmu aktif.

## H2. Buat Cloudflare Tunnel di mini PC

1. Di dashboard Cloudflare, buka **Zero Trust**, lalu **Networks → Tunnels**. Di dashboard versi baru, menunya juga bisa ada di **Networking → Tunnels**.
   Kalau baru pertama kali membuka Zero Trust, kamu akan diminta membuat *team name* (bebas, misalnya `mrstream`) dan memilih paket **Free**.
2. Klik **Create a tunnel**, lalu pilih **Cloudflared**.
3. Beri nama, misalnya **`minipc-rumah`**, lalu klik **Save tunnel**.
4. Di bagian *Choose your environment*, pilih **Windows** dan **64-bit**:
   1. Unduh **cloudflared** lewat link di halaman itu, lalu instal (klik Next sampai selesai).
   2. Salin perintah di kotak yang berawalan `cloudflared.exe service install eyJ...`.
   3. Tempel dan jalankan di **Terminal (Admin)** mini PC.
      Kalau muncul *cloudflared is not recognized*, jalankan dulu `cd "C:\Program Files (x86)\cloudflared"`, lalu ulangi perintahnya.
   > Teks panjang `eyJ...` itu adalah kunci tunnel. **Jangan dibagikan.**
5. Tunggu sampai di bawah halaman muncul *Connectors* dengan status **Connected**, lalu klik **Next**.
   cloudflared sekarang terpasang sebagai *service* Windows dan menyala otomatis setiap Windows menyala.
6. Di bagian **Public hostname** (atau *Route traffic*), isi:
   | Kolom | Isi |
   |---|---|
   | Subdomain | `nonton` |
   | Domain | `mrstream.my.id` |
   | Path | *(kosongkan)* |
   | Service Type | `HTTP` |
   | URL | `127.0.0.1:8080` |
7. Klik **Save** (atau *Complete setup*). Cloudflare otomatis membuat DNS `nonton.mrstream.my.id` dan sertifikat HTTPS-nya.

> WebSocket (dipakai untuk sinkronisasi) sudah otomatis didukung, tidak perlu disetel.

## H3. Ubah konfigurasi server

1. Di Terminal (Admin): `notepad C:\MR-Stream\server\.env`
2. Tambahkan dua baris ini (atau hapus tanda `#` di depannya kalau sudah ada):
   ```
   HOST=127.0.0.1
   TRUST_PROXY=cloudflare
   ```
   | Baris | Gunanya |
   |---|---|
   | `HOST=127.0.0.1` | Server hanya bisa dihubungi lewat tunnel. Orang lain di WiFi yang sama tidak bisa langsung masuk |
   | `TRUST_PROXY=cloudflare` | Lewat tunnel, semua koneksi terlihat datang dari mini PC sendiri. Dengan baris ini, server membaca alamat asli setiap HP dari Cloudflare. Jadi kalau ada orang yang salah memasukkan password berkali-kali, **hanya dia** yang diblokir, bukan kamu dan pasangan |
3. Kalau **tidak** memakai Jellyfin, beri tanda `#` di depan semua baris `JELLYFIN_...`, misalnya `#JELLYFIN_URL=http://localhost:8096`.
4. Pastikan **`ACCESS_CODE` panjang dan sulit ditebak**, minimal 16 karakter, misalnya `KopiSenja-Hujan-2026-Bintang`. Sekarang server bisa dijangkau dari internet.
5. Simpan, lalu jalankan:
   ```powershell
   cd C:\MR-Stream
   powershell -ExecutionPolicy Bypass -File windows\install-autostart.ps1
   ```
   Hasilnya harus `BERHASIL...`. Baris *Alamat server ... 100.x.y.z:8080* boleh diabaikan.

## H4. Tes dari HP

1. **Matikan WiFi** di HP supaya benar-benar lewat internet luar (data seluler).
2. Buka Chrome dan masuk ke **`https://nonton.mrstream.my.id/api/health`**. Harus muncul `"ok":true`.

## H5. Isi aplikasi (HP kamu dan pasangan)

APK sudah membawa **alamat bawaan `nonton.mrstream.my.id`** (lihat [H7](#h7-mengganti-alamat-server-bawaan) untuk menggantinya).
Begitu dipasang, aplikasi langsung masuk ke lobby. Nama otomatis memakai nama HP, misalnya *POCO X6 Pro*.

- **HP pasangan:** tidak perlu mengisi apa pun, langsung bisa **Gabung**. Kalau ingin mengganti nama, ketuk ⚙.
- **HP kamu (host):** ketuk ⚙ **Pengaturan** sekali, lalu isi:

  | Kolom | Isi |
  |---|---|
  | Alamat server | Biarkan seperti apa adanya (`nonton.mrstream.my.id`). Kalau dikosongkan, aplikasi juga memakai alamat bawaan |
  | Nama kamu | Namamu |
  | Kode akses server | `ACCESS_CODE` |

- Kalau mengetik alamat sendiri, tulis **tanpa** `:8080` dan tanpa `http://`. Aplikasi otomatis memakai `https://`.
- Untuk pasangan, cukup kirim **file APK**. Tidak ada undangan Tailscale dan tidak perlu memasang aplikasi lain.
- Setiap kali mau nonton, bagikan **kode room + password room** seperti biasa (Bagian D).
- Kalau sudah tidak memakai Jellyfin, aplikasi Tailscale di HP boleh dihapus.

## H6. Pengamanan tambahan (disarankan)

Di dashboard Cloudflare, pilih domain **mrstream.my.id**, lalu:

1. **SSL/TLS → Edge Certificates**: aktifkan **Always Use HTTPS**.
2. **Security → WAF → Custom rules → Create rule**: blokir akses dari luar Indonesia.
   - Nama: `Hanya Indonesia`.
   - Field **Country**, operator **does not equal**, value **Indonesia**.
   - Action: **Block**, lalu klik **Deploy**.
   - Kalau sedang ke luar negeri, matikan sementara rule ini.
3. **Jangan** pasang *Cloudflare Access* (halaman login Zero Trust), *I'm Under Attack mode*, atau *Bot Fight Mode* untuk domain ini. Fitur-fitur itu menampilkan halaman tantangan untuk browser, yang tidak bisa dilewati aplikasi, sehingga aplikasi gagal terhubung.

## H7. Mengganti alamat server bawaan

Alamat bawaan ditanam ke dalam APK saat dibangun di GitHub Actions. Kalau suatu saat domainmu berganti, misalnya menjadi `nobar.domainbaru.com`:

1. **Arahkan domain baru ke mini PC.**
   1. Ulangi H1 untuk domain baru.
   2. Di tunnel (Zero Trust → Networks → Tunnels → tunnelmu → **Public Hostname**), tambahkan hostname baru → `HTTP` `127.0.0.1:8080`.
   3. Hostname lama boleh dibiarkan dulu sampai semua HP sudah memakai APK baru.
2. **Ganti alamat bawaan aplikasi**, pilih salah satu cara:
   - **Cara termudah, tanpa mengubah kode:**
     1. Buka https://github.com/wawanferd/MR-Stream → **Settings → Secrets and variables → Actions** → tab **Variables** → **New repository variable**.
     2. Isi Name: `MRSTREAM_SERVER_URL`, Value: `nobar.domainbaru.com`, lalu klik **Add variable**.
     3. Untuk menggantinya lagi nanti, klik ✏️ di variabel itu.
   - **Lewat file:** ubah baris `MRSTREAM_SERVER_URL=` di `android/gradle.properties` (bisa langsung diedit di GitHub: buka file → ✏️ → **Commit changes**).
     Kalau variabel GitHub di atas juga diisi, **variabel GitHub yang dipakai**.
3. **Bangun ulang APK.**
   1. Buka https://github.com/wawanferd/MR-Stream/actions → **Build** → **Run workflow** → pilih branch `main` → **Run workflow**.
      Cara 2 (lewat file) otomatis memicu build setelah commit.
   2. Unduh **mr-stream-debug-apk** dari run yang selesai, lalu pasang di HP kamu dan kirim ke pasangan.
4. **Selesai.** HP yang masih memakai alamat bawaan (tidak pernah mengetik alamat sendiri di Pengaturan) otomatis pindah ke alamat baru setelah APK baru dipasang.
   Kalau di Pengaturan pernah diketik alamat sendiri, buka ⚙ lalu kosongkan kolom **Alamat server**, atau isi dengan alamat baru, lalu **Simpan**.

> Alamat bisa berupa domain (`nonton.domain.com`, otomatis `https://`) atau alamat Tailscale (`100.x.y.z:8080`). Isi `MRSTREAM_SERVER_URL` dengan **kosong** kalau ingin aplikasi menanyakan alamat server saat pertama dibuka.

Yang tetap menjaga server: `ACCESS_CODE` (hanya kamu yang bisa membuat room dan memasang extension), password setiap room, dan blokir otomatis setelah 8 kali salah dalam 10 menit (per HP).

---

## Kalau ada masalah

| Gejala | Penyebab & solusi |
|---|---|
| `start-server.cmd` langsung tertutup, atau muncul `ACCESS_CODE must be set...` | `ACCESS_CODE` di `server\.env` kosong atau kurang dari 8 karakter |
| `JELLYFIN_USERNAME is required...` | Baris `JELLYFIN_USERNAME` di `.env` kosong |
| `EADDRINUSE :8080` | Server sudah jalan lewat autostart. Tutup `start-server.cmd` |
| `/api/health` terbuka di mini PC, tapi tidak dari HP | Pastikan Tailscale di HP aktif dan alamatnya memakai `100.x.y.z`, **bukan** `192.168...`. Jalankan ulang `install-autostart.ps1` untuk membuat ulang aturan firewall |
| "Kode akses server salah" | Kode di Pengaturan aplikasi harus sama persis dengan `ACCESS_CODE` |
| "Kode room atau password salah" | Periksa kodenya (6 huruf/angka) dan password-nya. Room yang kosong lebih dari 30 menit otomatis dihapus, jadi buat room baru |
| Daftar film kosong / `jf: Jellyfin login failed` | Username atau password `nobar` di `.env` salah, atau Jellyfin belum jalan (buka http://localhost:8096) |
| Film tidak mau diputar ("Gagal memutar film") | `JELLYFIN_PUBLIC_URL` harus `http://100.x.y.z:8096`, **bukan** `localhost`. Coba buka alamat itu dari Chrome di HP |
| Sering buffering | Turunkan kualitas di HP (720p/480p), cek upload internet rumah, dan aktifkan hardware acceleration (A3) |
| CPU mini PC 100% saat menonton | Jellyfin meng-encode ulang video tanpa bantuan GPU. Aktifkan hardware acceleration, atau pilih kualitas **Asli** |
| Subtitle tidak muncul | Ketuk ikon **CC**. Subtitle berupa gambar (PGS dari Blu-ray) tidak didukung, pakai file `.srt` |
| Extension tidak muncul di *Pilih film* | Buka 🧩, lalu cek tulisan "Gagal dimuat". Ketuk ↻. Pastikan mini PC terhubung ke internet |
| Setelah mati listrik, tidak bisa diakses | Atur BIOS *Restore on AC Power Loss → Power On* (A1). Tailscale, Jellyfin, dan server akan menyala sendiri |
| *(Bagian H)* Chrome di HP menampilkan *This site can't be reached* atau `DNS_PROBE...` | Domain belum **Active** di Cloudflare (H1). Cek nameserver di penyedia domain, lalu tunggu |
| *(Bagian H)* Cloudflare **Error 1033** | cloudflared di mini PC mati. Di Terminal (Admin): `Restart-Service cloudflared`. Cek juga status tunnel di dashboard (harus *Healthy*) |
| *(Bagian H)* Cloudflare **502 Bad Gateway** | Tunnel jalan, tapi server MR-Stream mati atau URL di Public hostname salah. URL harus `127.0.0.1:8080` dengan type `HTTP`. Cek http://127.0.0.1:8080/api/health di mini PC |
| *(Bagian H)* Browser HP bisa membuka `/api/health`, tapi aplikasi gagal terhubung | Alamat di aplikasi harus `nonton.mrstream.my.id`, tanpa `:8080`. Matikan juga Bot Fight Mode, Under Attack mode, atau Cloudflare Access (H6) |
| *(Bagian H)* Semua orang kena "Terlalu banyak percobaan gagal" | `TRUST_PROXY=cloudflare` belum ada di `.env` (H3). Tambahkan, lalu jalankan ulang `install-autostart.ps1` |
| Pasangan tidak bisa terhubung | Undangan *Share* Tailscale belum diterima, Tailscale di HP-nya belum aktif, atau alamat server di aplikasinya salah |

---

## Lampiran: catatan yang perlu disimpan

Isi dan simpan di tempat aman. **Jangan bagikan** baris yang bertanda 🔒.

| Item | Nilai |
|---|---|
| IP Tailscale mini PC | `100.___.___.___` |
| Alamat server (untuk aplikasi) | `100.___.___.___:8080`, atau `nonton.mrstream.my.id` (Bagian H) |
| Akun Cloudflare 🔒 | email: ________ |
| Akun admin Jellyfin 🔒 | user: ________ / pass: ________ |
| User Jellyfin `nobar` 🔒 | pass: ________ |
| `ACCESS_CODE` 🔒 | ________ |
| Password room (boleh diganti setiap nonton) | ________ |
| *(Opsional)* R2 Account ID / bucket | ________ / ________ |

**Yang dibagikan ke pasangan:** undangan Tailscale (tidak perlu kalau memakai Bagian H), file APK, alamat server, lalu **kode room + password room** setiap kali mau nonton.
