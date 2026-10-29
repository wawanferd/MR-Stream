# Desain UI

Arah visual diambil dari beberapa shot di Dribbble (dicek Oktober 2026):

| Referensi | Yang diambil |
|---|---|
| [Movie Player App: Watch Party, Mani Djalilzadeh](https://dribbble.com/shots/26491279-Movie-Player-App-Watch-Party) | Tema gelap indigo, aksen biru menyala, label "Hosted by", avatar penonton di room |
| [AI Movie Streaming App, Dark UI/UX (Cinevia)](https://dribbble.com/shots/27640208-AI-Movie-Streaming-App-Dark-UI-UX) | Latar hampir hitam, satu warna aksen, tombol pill, player membulat di atas detail |
| [Streamix: Movie Streaming App](https://dribbble.com/shots/25946158-Streamix-Movie-Streaming-App) | Kartu poster rasio 2:3 dengan sudut besar, metadata kecil di bawah judul |
| [CineVerse: Movie Streaming App UI](https://dribbble.com/shots/25893905-CineVerse-Movie-Streaming-App-UI) | Kolom cari berbentuk pill, chip kecil di atas poster |

## Token

Semua token ada di `android/app/src/main/java/com/mrstream/ui/Theme.kt` (`Palette`).

| Token | Warna | Dipakai untuk |
|---|---|---|
| Background | `#0A0A12` | Latar layar |
| Surface / SurfaceHigh | `#14141F` / `#1C1C2A` | Kartu, kolom input, tab aktif |
| Outline | `#2A2A3C` | Garis kartu |
| Accent | gradasi `#7B61FF` → `#2E8BFF` | Tombol utama, logo, ikon aplikasi |
| Success / Warning / Danger | `#3DDC97` / `#FFB547` / `#FF5C7A` | Status penonton: siap / memuat / macet, badge LIVE |

Bentuk: kartu 24dp, player 20dp, poster 16dp, tombol dan chip berbentuk pill.
Tipografi: judul besar ExtraBold dengan letter-spacing rapat, label kecil huruf kapital (`Eyebrow`).

## Layar

1. **Pengaturan**: alamat server (Tailscale), nama, dan kode akses opsional.
2. **Lobby**: hero "Nonton bareng, *detik yang sama.*", tab pill *Gabung / Buat room*, input kode room besar dengan huruf monospace.
3. **Room**: player 16:9 membulat di atas, lalu badge LIVE + "Hosted by", judul film, banner kuning saat menunggu, dan deretan avatar dengan cincin status.
   - Host melihat tombol gradasi *Pilih film*.
   - Saat HP miring atau tombol fullscreen ditekan, player memenuhi layar.
4. **Pilih film**: kolom cari pill dan grid poster 2:3 dengan chip sumber (*Mini PC* / *Cloud*).
