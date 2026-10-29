# Tutorial: Setup MR Stream di Mini PC Windows sampai Nonton Bareng

Tutorial ini membawa kamu dari mini PC Windows yang masih kosong sampai bisa nonton bareng pasangan dengan posisi film yang sama persis.
Perkiraan waktu: **±1 jam**. Sebagian besar waktunya untuk instalasi dan Jellyfin membaca koleksi film.

## Gambaran akhirnya

```
         RUMAH (mini PC Windows)                           DI MANA SAJA
┌──────────────────────────────────────────┐
│  Jellyfin  (port 8096)  ◀── folder Film  │      Tailscale     ┌──────────────┐
│     ▲                                    │◀══════════════════▶│ HP kamu      │
│     │                                    │  (jaringan privat  │ MR Stream    │
│  Server MR-Stream (port 8080)            │   terenkripsi)     ├──────────────┤
│  room, password, sinkron play/pause      │◀══════════════════▶│ HP pasangan  │
└──────────────────────────────────────────┘                    │ MR Stream    │
                                                                └──────────────┘
```

- **Jellyfin** menyimpan dan mengalirkan film. Kalau formatnya tidak cocok dengan HP, Jellyfin mengonversinya otomatis.
- **Server MR-Stream** mengatur room, mengecek password, dan menyamakan play, pause, serta posisi film.
- **Tailscale** menghubungkan HP ke mini PC dari mana saja, tanpa membuka port router. Cara ini juga bekerja kalau internet rumah memakai CGNAT, seperti umumnya di Indonesia.

## Yang perlu disiapkan

| | Keterangan |
|---|---|
| Mini PC | Windows 10/11 64-bit, sebaiknya terhubung dengan kabel LAN |
| Film | File `.mp4` / `.mkv` / `.mov` milikmu, dikumpulkan di satu folder, misalnya `D:\Film` |
| Akun | GitHub (untuk mengunduh kode & aplikasi), Tailscale (gratis; daftar pakai akun Google) |
| HP | POCO X6 Pro / X5 Pro (atau Android 8+) kamu dan pasangan |

> **Ketik perintah di mana?** Semua perintah di tutorial ini diketik di **Terminal (Admin)**.
> Caranya: klik kanan tombol **Start**, lalu pilih **Terminal (Admin)** (di Windows 10 namanya *Windows PowerShell (Admin)*), lalu klik **Yes**.

---

## Langkah 1: Siapkan Windows agar selalu menyala

Mini PC harus tetap menyala supaya film bisa diputar kapan saja.

1. Matikan mode sleep saat tersambung listrik. Di **Terminal (Admin)**, ketik:
   ```powershell
   powercfg /change standby-timeout-ac 0
   powercfg /change hibernate-timeout-ac 0
   ```
   Cara lewat menu: **Settings → System → Power** → *Screen and sleep* → *When plugged in, put my device to sleep after* → **Never**.
2. Supaya Windows Update tidak me-restart mini PC saat kamu menonton: **Settings → Windows Update → Advanced options → Active hours**, lalu atur jamnya, misalnya 08:00–24:00.
3. *(Disarankan)* Supaya mini PC menyala sendiri setelah mati listrik:
   - Masuk BIOS dengan menekan `Del` atau `F2` saat mini PC baru menyala.
   - Cari pengaturan **Restore on AC Power Loss** (atau *After Power Failure*), lalu pilih **Power On**.
   - Semua komponen MR Stream di tutorial ini akan menyala otomatis tanpa perlu login.
4. Rapikan folder film. Contoh susunan yang membuat Jellyfin mudah mengenali judul dan poster:
   ```
   D:\Film\
     Dune (2021)\
       Dune (2021).mkv
       Dune (2021).id.srt      ← subtitle (opsional)
     Interstellar (2014)\
       Interstellar (2014).mp4
   ```
   > Sebaiknya simpan film di luar folder `C:\Users\...` (misalnya `D:\Film` atau `C:\Film`). Jellyfin yang berjalan sebagai *service* kadang tidak punya izin membaca folder milik user.

---

## Langkah 2: Pasang Tailscale di mini PC

1. Unduh dan pasang dari **https://tailscale.com/download/windows**.
2. Setelah terpasang, klik ikon Tailscale di taskbar (pojok kanan bawah, dekat jam), pilih **Log in**, lalu login di browser. Akun Google juga bisa.
3. Klik ikon Tailscale lagi, buka **Preferences**, lalu centang **Run unattended**.
   Dengan begitu Tailscale tetap jalan walaupun belum ada yang login ke Windows.
4. Buka **https://login.tailscale.com/admin/machines**.
   - Di baris mini PC, klik **⋯**, lalu pilih **Disable key expiry**.
   - Tanpa ini, mini PC harus login ulang ke Tailscale setiap ±6 bulan.
5. **Catat IP Tailscale mini PC.** Klik ikon Tailscale. IP-nya berbentuk `100.x.y.z`, misalnya `100.101.102.103`.
   Kamu juga bisa melihatnya lewat Terminal:
   ```powershell
   tailscale ip -4
   ```
   > Di sisa tutorial ini, `100.x.y.z` berarti **IP mini PC kamu**.

---

## Langkah 3: Pasang dan atur Jellyfin

### 3a. Instal
1. Unduh **Jellyfin Server untuk Windows (x64)** dari **https://jellyfin.org/downloads/windows**.
2. Jalankan installer.
   - Kalau ada pilihan jenis instalasi, pilih **Install as a Service**, supaya Jellyfin jalan otomatis tanpa perlu login.
   - Kalau ditanya akun service, pilih **Local System** supaya Jellyfin bisa membaca folder film di drive mana pun.
3. Setelah selesai, buka **http://localhost:8096** di browser mini PC.

### 3b. Wizard pertama kali
1. Pilih bahasa, lalu buat **akun admin**: username dan password untukmu sendiri, simpan baik-baik.
2. **Add Media Library**:
   - *Content type*: **Movies**
   - *Folders*: klik **+**, lalu pilih `D:\Film`
   - *Preferred metadata language*: Indonesian atau English
   - Klik **OK**
3. Bagian *Remote access*: biarkan **Allow remote connections** tercentang.
4. Klik **Finish**, lalu login dengan akun admin.
5. Tunggu sampai Jellyfin selesai memindai film (poster mulai muncul di halaman Home). Prosesnya bisa beberapa menit.

### 3c. Buat user khusus untuk MR Stream
Server MR-Stream **jangan** memakai akun admin. Buat user terbatas:

1. Klik ikon profil (kanan atas), lalu pilih **Dashboard → Users → +** (Add User).
2. Isi username `nobar` dan sebuah password, misalnya `NobarRumah2026!`.
3. Di bagian *Library access*:
   - Hilangkan centang **Enable access to all libraries**.
   - Centang hanya library **Movies**.
   - Klik **Save**.
4. Buka user `nobar`, masuk ke tab **Profile**. Pastikan opsi-opsi *Allow media playback*, termasuk yang menyebut *transcoding*, tetap **tercentang** (biasanya sudah tercentang secara default).

### 3d. Aktifkan hardware acceleration (sangat disarankan)
Fitur ini membuat konversi video (misalnya saat memilih kualitas 720p di aplikasi) jauh lebih ringan.

1. Cek GPU mini PC: buka **Task Manager → Performance → GPU 0**.
2. Buka Jellyfin **Dashboard → Playback → Transcoding** (di versi lama namanya *Dashboard → Playback*).
3. Pilih *Hardware acceleration* sesuai GPU:
   | GPU mini PC | Pilih |
   |---|---|
   | Intel UHD / Iris / Arc (paling umum di mini PC) | **Intel QuickSync (QSV)** |
   | AMD Radeon | **AMD AMF** |
   | NVIDIA | **Nvidia NVENC** |
4. Centang decoding untuk **H264**, **HEVC**, dan **VP9** (kalau ada), lalu pastikan *Enable hardware encoding* tercentang.
5. Klik **Save**.

---

## Langkah 4: Pasang server MR-Stream

### 4a. Pasang Node.js dan Git
Di **Terminal (Admin)**:
```powershell
winget install OpenJS.NodeJS.LTS
winget install Git.Git
```
**Tutup Terminal, lalu buka lagi Terminal (Admin)** supaya perintah `node` dan `git` dikenali.
Cek dengan `node --version`. Hasilnya harus `v20` atau lebih baru.

### 4b. Unduh kode MR-Stream
```powershell
git clone -b claude/charming-meitner-0js5jo https://github.com/wawanferd/MR-Stream.git C:\MR-Stream
cd C:\MR-Stream
```
- Kalau repo-nya privat, akan muncul jendela login GitHub. Login saja.
- Kalau nanti branch ini sudah digabung ke `main`, hapus bagian `-b claude/charming-meitner-0js5jo`.

### 4c. Isi konfigurasi
```powershell
copy server\.env.example server\.env
notepad server\.env
```
Ubah baris-baris berikut, lalu **Save** (Ctrl+S):

| Baris | Isi dengan |
|---|---|
| `ACCESS_CODE=` | Kode rahasiamu sendiri, minimal 8 karakter, misalnya `KopiSenja2026`. Kode ini hanya untuk kamu, yang membuat room |
| `JELLYFIN_USERNAME=` | `nobar` |
| `JELLYFIN_PASSWORD=` | Password user `nobar` dari langkah 3c |
| `JELLYFIN_PUBLIC_URL=` | `http://100.x.y.z:8096`, pakai IP Tailscale dari langkah 2 |

Baris lain biarkan saja. Bagian R2 boleh tetap kosong sampai kamu sampai di Langkah 9.

### 4d. Coba jalankan
Klik dua kali file **`C:\MR-Stream\windows\start-server.cmd`**.
Jendela hitam akan terbuka dan menampilkan:
```
MR-Stream server listening on :8080 (sources: jf)
```
Buka **http://localhost:8080/api/health** di browser. Kalau muncul `"ok":true` dan `"sources":["jf"]`, berarti berhasil.

Setelah itu **tutup jendela hitam itu** sebelum lanjut ke langkah berikutnya.

### 4e. Jalankan otomatis setiap Windows menyala
Di **Terminal (Admin)**:
```powershell
cd C:\MR-Stream
powershell -ExecutionPolicy Bypass -File windows\install-autostart.ps1
```
Skrip ini melakukan beberapa hal:
- Mendaftarkan server sebagai tugas yang jalan saat Windows menyala, tanpa perlu login. Kalau server mati, tugas ini akan me-restart-nya otomatis.
- Membuka firewall untuk port 8080 dan 8096, **hanya untuk perangkat di Tailscale**.
- Menyalakan server, mengeceknya, lalu menampilkan alamat yang perlu dimasukkan di aplikasi:
  ```
  BERHASIL. Server MR-Stream jalan di port 8080. Sumber film: jf
  Alamat server untuk aplikasi di HP:  100.x.y.z:8080
  ```

> Setiap kali mengubah `server\.env`, jalankan ulang perintah di atas supaya perubahannya terpakai.

---

## Langkah 5: Tes dari HP kamu

1. Pasang aplikasi **Tailscale** dari Play Store, lalu login dengan **akun yang sama** seperti di mini PC. Aktifkan sakelarnya.
   Ikon kunci akan muncul di status bar.
2. Buka Chrome di HP dan buka **`http://100.x.y.z:8080/api/health`**. Hasilnya harus `"ok":true`.
3. Buka juga **`http://100.x.y.z:8096`**. Halaman login Jellyfin harus muncul.

Kalau keduanya terbuka, jaringannya sudah beres. Kalau tidak, lihat bagian [Kalau ada masalah](#kalau-ada-masalah).

---

## Langkah 6: Pasang aplikasi MR Stream di HP

1. Di HP (atau di PC, lalu kirim filenya ke HP), buka **https://github.com/wawanferd/MR-Stream/actions**, lalu login GitHub.
2. Klik run **Build** paling atas yang bercentang hijau. Di bagian bawah, buka *Artifacts* dan unduh **mr-stream-debug-apk**.
3. Hasil unduhannya berupa file `.zip`. Ekstrak dengan aplikasi **File Manager** di HP, lalu ketuk **app-debug.apk**.
4. HyperOS akan meminta izin *Install unknown apps*. Izinkan untuk File Manager atau Chrome.
   Kalau muncul pemindaian keamanan, pilih **Install anyway** (aplikasi ini kamu build sendiri).
5. Buka **MR Stream** dan isi **Pengaturan**:
   | Kolom | Isi |
   |---|---|
   | Alamat server | `100.x.y.z:8080` |
   | Nama kamu | Nama yang tampil di room |
   | Kode akses server | `ACCESS_CODE` dari langkah 4c. **Hanya di HP kamu** |

---

## Langkah 7: Ajak pasangan atau teman

Lakukan sekali untuk setiap orang.

1. **Bagikan akses mini PC lewat Tailscale.**
   - Buka **https://login.tailscale.com/admin/machines**.
   - Di baris mini PC, klik **⋯** lalu **Share...**, kemudian salin link undangan dan kirim ke pasangan.
   - Pasangan memasang aplikasi Tailscale, membuka link undangan, lalu login dengan **akunnya sendiri** dan menerima undangan.
   - Mini PC kamu akan muncul di Tailscale mereka. Mereka **hanya** bisa mengakses mini PC itu, bukan perangkatmu yang lain.
2. **Kirim APK** ke pasangan, misalnya lewat WhatsApp atau Telegram sebagai dokumen. Mereka memasangnya seperti di langkah 6.
3. Di aplikasi pasangan, isi Pengaturan:
   - Alamat server: `100.x.y.z:8080`, sama seperti punyamu.
   - Nama: nama mereka.
   - Kode akses server: **kosongkan**.
4. Pasangan cukup mengaktifkan Tailscale setiap kali mau nonton.

---

## Langkah 8: Nonton bareng pertama kali 🎬

1. **Kamu (host):** buka MR Stream → tab **Buat room** → isi password room, misalnya `popcorn` → **Buat room**.
2. Di bagian atas muncul **kode room**, misalnya `K7M2QX`. Ketuk ikon **share** untuk mengirim kodenya. Kirim password room secara terpisah.
3. **Pasangan:** pastikan Tailscale aktif → buka MR Stream → tab **Gabung room** → masukkan kode dan password → **Gabung**.
4. Kalian berdua akan saling melihat avatar di bagian **Penonton**:
   - Cincin hijau berarti siap.
   - Cincin kuning berarti sedang memuat.
5. **Host:** ketuk **Pilih film**, lalu pilih judul dari koleksi (yang bertanda *Mini PC* berasal dari Jellyfin).
6. Tunggu sampai semua avatar berwarna hijau, lalu tekan **▶ Play**. Film berjalan di kedua HP pada detik yang sama.
   - Pause, play, dan geser dari HP **siapa pun** akan berlaku untuk semua.
   - Kalau salah satu HP memuat (buffering), yang lain otomatis menunggu.
   - Miringkan HP untuk layar penuh.
7. **Kualitas:** ketuk **Kualitas: Asli** di bawah judul untuk mengganti kualitas **di HP itu saja**.
   - Contohnya, pasangan yang memakai data seluler bisa memilih **720p** (±1,8 GB/jam).
   - Kalau film sering tersendat, aplikasi akan menawarkan untuk menurunkan kualitas.

> **Kecepatan upload internet rumah itu penting.** Kalau pasangan menonton dari luar rumah, film dikirim dari mini PC memakai *upload* internet rumahmu.
> Cek kecepatannya di speedtest.net dari mini PC.
> Kalau upload-nya di bawah ±20 Mbps, minta penonton dari luar rumah memilih 1080p atau 720p.

---

## Langkah 9 (opsional): Film di Cloudflare R2

R2 berguna kalau kamu ingin menonton tanpa bergantung pada mini PC atau upload internet rumah.
Film diunggah sekali ke cloud. Biaya bandwidth keluar dari R2 gratis, yang dibayar hanya penyimpanan (10 GB pertama gratis).

### 9a. Siapkan R2
1. Login ke **https://dash.cloudflare.com** lalu buka **R2 Object Storage**.
   Aktivasi R2 meminta kartu atau metode pembayaran, walaupun pemakaiannya masih dalam kuota gratis.
2. **Create bucket**, misalnya dengan nama `mr-stream`. Biarkan **privat** (jangan aktifkan public access).
3. Catat **Account ID** yang tertera di halaman R2.
4. Buka **Manage API tokens → Create API token** dan buat dua token:
   - Token **untuk server**: izin **Object Read only**, khusus bucket `mr-stream`. Masukkan *Access Key ID* dan *Secret Access Key*-nya ke `server\.env`.
   - Token **untuk upload**: izin **Object Read & Write**. Token ini hanya dipakai rclone di PC, **jangan** dimasukkan ke `.env`.
5. Isi `server\.env`, lalu jalankan ulang `windows\install-autostart.ps1`:
   ```
   R2_BUCKET=mr-stream
   R2_ACCOUNT_ID=<Account ID>
   R2_ACCESS_KEY_ID=<Access Key ID token server>
   R2_SECRET_ACCESS_KEY=<Secret token server>
   R2_PREFIX=film/
   ```

### 9b. Siapkan dan unggah film
R2 tidak bisa mengonversi film, jadi film harus disiapkan dulu supaya pasti bisa diputar di HP.
1. Pasang alatnya di **Terminal (Admin)**, lalu tutup dan buka lagi Terminal:
   ```powershell
   winget install Gyan.FFmpeg
   winget install Rclone.Rclone
   ```
2. Atur rclone sekali. Jalankan `rclone config` lalu jawab:
   - `n` (new remote), nama: `r2`
   - Storage: **Amazon S3 Compliant** (ketik `s3`)
   - Provider: **Cloudflare**
   - `access_key_id` dan `secret_access_key`: isi dengan **token upload**
   - Endpoint: `https://<Account ID>.r2.cloudflarestorage.com`
   - Pertanyaan lain: tekan Enter (pakai jawaban default)
3. Buka **Git Bash** (cari di menu Start; sudah terpasang bersama Git), lalu jalankan:
   ```bash
   cd /c/MR-Stream
   tools/prepare-video.sh --variants 720p,480p "/d/Film/Dune (2021)/Dune (2021).mkv" /d/siap-upload
   ```
   Hasilnya di `D:\siap-upload`:
   - `Dune (2021).mp4`: kualitas asli, audio diubah ke AAC
   - `Dune (2021).720p.mp4` dan `Dune (2021).480p.mp4`: pilihan kualitas yang lebih ringan
   - `Dune (2021).<bahasa>.srt`: subtitle, kalau ada di dalam file
4. Unggah ke R2 (dari Terminal biasa):
   ```powershell
   rclone copy D:\siap-upload r2:mr-stream/film/ --progress
   ```
5. Di aplikasi, buka **Pilih film** lalu ketuk ↻. Film R2 akan muncul dengan tanda **Cloud**.
   Kalau ingin ada poster, unggah juga file gambar dengan nama yang sama, misalnya `Dune (2021).jpg`.

---

## Langkah 10 (opsional): Extension

Selain film dari mini PC dan R2, kamu bisa menambah sumber film lewat **extension**, seperti di CloudStream.
1. Di aplikasi, buka **Pilih film**, lalu ketuk ikon **🧩** di kanan atas.
2. Di bagian *Repository → MR-Stream Bawaan*, pasang **Internet Archive** untuk film dan serial klasik domain publik.
3. Kembali ke *Pilih film*. Baris-baris film baru dari extension sekarang muncul.

Extension yang dipasang tersimpan di `C:\MR-Stream\server\data\extensions`.
Panduan lengkap, termasuk cara membuat extension sendiri, ada di **[EXTENSIONS.md](EXTENSIONS.md)**.

---

## Perawatan

| Keperluan | Caranya |
|---|---|
| Update MR-Stream | Di Terminal (Admin): `cd C:\MR-Stream` lalu `powershell -ExecutionPolicy Bypass -File windows\update.ps1`. Setelah itu unduh APK baru dari GitHub Actions |
| Mengubah `.env` | Simpan file, lalu jalankan ulang `windows\install-autostart.ps1` |
| Melihat log server | Buka `C:\MR-Stream\server\logs\server.log`. File ini boleh dihapus kalau sudah terlalu besar |
| Menambah film (Jellyfin) | Salin film ke `D:\Film`. Jellyfin memindai otomatis, atau buka **Dashboard → Libraries → Scan All Libraries** |
| Mematikan autostart | `powershell -ExecutionPolicy Bypass -File windows\install-autostart.ps1 -Uninstall` |

---

## Kalau ada masalah

| Gejala | Penyebab & solusi |
|---|---|
| `start-server.cmd` langsung menutup atau menampilkan `ACCESS_CODE must be set...` | `ACCESS_CODE` di `server\.env` kosong atau kurang dari 8 karakter |
| `JELLYFIN_USERNAME is required...` | Baris `JELLYFIN_USERNAME` di `.env` kosong |
| `EADDRINUSE :8080` | Server sudah jalan, misalnya lewat autostart. Tutup `start-server.cmd`. Kalau perlu, ganti `PORT` di `.env` |
| `/api/health` terbuka di mini PC tapi tidak dari HP | Pastikan sakelar Tailscale di HP aktif dan alamatnya memakai IP `100.x.y.z`, bukan `192.168...`. Jalankan ulang `install-autostart.ps1` untuk membuat ulang aturan firewall |
| Aplikasi: "Kode akses server salah" saat membuat room | Kode di Pengaturan aplikasi harus sama persis dengan `ACCESS_CODE` |
| Aplikasi: "Kode room atau password salah" | Periksa kodenya (6 huruf/angka) dan password-nya. Room yang kosong lebih dari 30 menit otomatis dihapus, jadi buat room baru |
| Daftar film kosong, atau muncul error `jf: Jellyfin login failed` | Username atau password `nobar` di `.env` salah, atau Jellyfin belum jalan (buka http://localhost:8096) |
| Film tidak mau diputar / "Gagal memutar film" | `JELLYFIN_PUBLIC_URL` harus `http://100.x.y.z:8096`, **bukan** `localhost`. Coba buka alamat itu dari Chrome di HP |
| Film sering buffering | Turunkan kualitas di HP (720p/480p). Cek kecepatan upload rumah. Aktifkan hardware acceleration (langkah 3d) |
| CPU mini PC 100% saat menonton | Jellyfin sedang meng-encode ulang video tanpa bantuan GPU. Aktifkan langkah 3d, atau pilih kualitas **Asli** |
| Subtitle tidak muncul | Ketuk ikon **CC** di player. Subtitle berupa gambar (PGS di file Blu-ray) tidak didukung. Pakai file `.srt` |
| Setelah mati listrik, tidak bisa diakses | Atur BIOS *Restore on AC Power Loss → Power On* (langkah 1). Tailscale *Run unattended*, Jellyfin service, dan autostart MR-Stream akan menyala sendiri |
| Pasangan tidak melihat mini PC di Tailscale | Undangan *Share* belum diterima, atau mereka login dengan akun yang berbeda dari akun yang menerima undangan |
