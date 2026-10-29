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
3. **Pasangan:** nyalakan Tailscale → buka MR Stream → tab **Gabung room** → masukkan kode dan password → **Gabung**.
4. Kalian akan saling melihat avatar di bagian **Penonton**:
   - 🟢 hijau = siap
   - 🟡 kuning = sedang memuat
   - 🔴 merah = macet
5. **Host:** ketuk **Pilih film** lalu pilih dari baris **Koleksi kamu** (film di mini PC).
6. Tunggu sampai semua avatar berwarna hijau, lalu tekan **▶ Play**. Film berjalan di kedua HP pada detik yang sama.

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
| **Branch `main`** | Setelah pull request MR-Stream di-merge dan `main` dijadikan default branch di GitHub, jalankan sekali: `cd C:\MR-Stream`, `git fetch`, `git switch main`. Setelah itu `update.ps1` mengambil update dari `main` |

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
| Pasangan tidak bisa terhubung | Undangan *Share* Tailscale belum diterima, Tailscale di HP-nya belum aktif, atau alamat server di aplikasinya salah |

---

## Lampiran: catatan yang perlu disimpan

Isi dan simpan di tempat aman. **Jangan bagikan** baris yang bertanda 🔒.

| Item | Nilai |
|---|---|
| IP Tailscale mini PC | `100.___.___.___` |
| Alamat server (untuk aplikasi) | `100.___.___.___:8080` |
| Akun admin Jellyfin 🔒 | user: ________ / pass: ________ |
| User Jellyfin `nobar` 🔒 | pass: ________ |
| `ACCESS_CODE` 🔒 | ________ |
| Password room (boleh diganti setiap nonton) | ________ |
| *(Opsional)* R2 Account ID / bucket | ________ / ________ |

**Yang dibagikan ke pasangan:** undangan Tailscale, file APK, alamat server, lalu **kode room + password room** setiap kali mau nonton.
