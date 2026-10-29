# Extension MR Stream

MR Stream bisa ditambah **sumber film baru lewat extension**, dengan konsep yang sama seperti
[CloudStream](https://github.com/recloudstream/cloudstream):

| | CloudStream | MR Stream |
|---|---|---|
| Daftar extension | Repository `repo.json` → `plugins.json` | **Sama persis** (format JSON yang sama) |
| Isi extension | Plugin Kotlin (`.cs3`) yang dimuat di HP | File **JavaScript** yang dimuat di **server mini PC** |
| API provider | `MainAPI`: `getMainPage`, `search`, `load`, `loadLinks` | **Sama**: `getMainPage`, `search`, `load`, `loadLinks` |
| Parsing HTML | Jsoup | `mrstream.parseHtml()` (cheerio, mirip jQuery) |
| Dipasang di | Setiap HP | Sekali di mini PC, dan langsung dipakai semua HP di room |

> File `.cs3` CloudStream **tidak bisa** dipakai langsung, karena isinya kode Android yang sudah dikompilasi.
> Tapi logikanya mudah dipindahkan: keempat fungsinya punya nama dan peran yang sama.

### Kenapa extension berjalan di server, bukan di HP?
Di room nonton bareng, semua HP harus memutar film yang sama.
- Extension cukup dipasang **sekali** di mini PC. Pasangan atau temanmu tidak perlu memasang apa pun.
- Server meminta link ke situs sumber **satu kali**, lalu membagikannya ke semua anggota room. Pilihan kualitas per HP tetap berjalan.
- Kalau situs sumber butuh header (misalnya `Referer`), server meneruskannya ke player di setiap HP.

---

## Memakai extension

1. Di room, host menekan **Pilih film**, lalu ikon **🧩 Extension** di kanan atas.
2. Di bagian **Repository**, repo **MR-Stream Bawaan** sudah ada, berisi extension **Internet Archive** (film dan serial TV klasik domain publik, legal dan gratis).
   Tekan **Pasang**.
3. Kembali ke **Pilih film**. Baris baru muncul: *Film Populer*, *Film Noir*, *Serial TV Klasik*, *Kartun*, dan lain-lain.
4. Ketuk poster untuk membuka detailnya:
   - **Film**: tekan **Putar di room**.
   - **Serial**: pilih season, lalu ketuk episode yang ingin diputar.
5. Untuk mencari, ketik judul lalu tekan **cari** di keyboard. Hasil dari koleksi sendiri dan semua extension tampil bersama.

**Menambah repository lain**: tempel URL `repo.json` di kolom *Repository*, lalu tekan **Tambah**.
Extension dari repository itu akan muncul di daftar, siap dipasang.
Kalau ada versi baru, muncul tombol **Perbarui**.

> ⚠️ **Keamanan dan legalitas.** Extension menjalankan kode JavaScript di mini PC.
> Pasang hanya dari repository yang kamu percaya, sama seperti saat memakai CloudStream.
> Banyak repository CloudStream di internet mengambil film dari situs bajakan. MR Stream tidak menyertakan, merekomendasikan, atau mendukung repository semacam itu.
> Pastikan kamu berhak menonton konten dari setiap extension yang kamu pasang.

---

## Membuat extension sendiri

Sebuah extension adalah **satu file `.js`** yang memanggil `mrstream.registerProvider({...})` sekali.

```js
// my-source.js
mrstream.registerProvider({
  name: 'Sumber Saya',
  language: 'id',

  // Baris di halaman "Pilih film". "data" dikirim lagi ke getMainPage().
  mainPage: [
    { name: 'Terbaru', data: 'latest' },
    { name: 'Populer', data: 'popular' },
  ],

  async getMainPage(request, page) {
    const json = await mrstream.getJson(`https://api.contoh.id/films?sort=${request.data}&page=${page}`);
    return {
      items: json.results.map((f) => ({ id: String(f.id), title: f.title, year: f.year, posterUrl: f.poster })),
      hasNext: json.hasMore,
    };
  },

  async search(query) {
    const html = await mrstream.get(`https://contoh.id/cari?q=${encodeURIComponent(query)}`);
    const $ = mrstream.parseHtml(html);
    return $('.film-card').map((_, el) => ({
      id: $(el).attr('data-id'),
      title: $(el).find('h3').text().trim(),
      posterUrl: $(el).find('img').attr('src'),
    })).get();
  },

  // Detail. Untuk serial, isi "episodes"; setiap episode punya id sendiri.
  async load(id) {
    const f = await mrstream.getJson(`https://api.contoh.id/films/${id}`);
    return {
      id,
      title: f.title,
      year: f.year,
      plot: f.synopsis,
      posterUrl: f.poster,
      type: f.episodes ? 'series' : 'movie',
      episodes: (f.episodes ?? []).map((e) => ({ id: `${id}/${e.number}`, title: e.title, season: e.season, episode: e.number })),
    };
  },

  // Link video untuk sebuah film atau episode (id dari load()).
  async loadLinks(id) {
    const s = await mrstream.getJson(`https://api.contoh.id/stream/${id}`);
    return {
      links: [
        { url: s.hls, quality: 1080, headers: { Referer: 'https://contoh.id/' } }, // .m3u8 dikenali sebagai HLS
        { url: s.mp4_480, quality: '480p' },
      ],
      subtitles: [{ url: s.sub_id, label: 'Indonesia', language: 'id' }],
    };
  },
});
```

### Referensi API

| Fungsi provider | Wajib | Dipanggil saat | Hasil |
|---|---|---|---|
| `mainPage` (array) | – | Membuka *Pilih film* | `[{ name, data }]` |
| `getMainPage(request, page)` | – | Satu kali per baris `mainPage` | `{ items: [Item], hasNext }` atau `[Item]` |
| `search(query)` | ✔ | Menekan cari | `[Item]` |
| `load(id)` | ✔ | Membuka detail | `{ id, title, type, year?, plot?, posterUrl?, backdropUrl?, episodes?: [{ id, title, season?, episode? }] }` |
| `loadLinks(id)` | ✔ | Film atau episode diputar di room | `{ links: [{ url, quality?, kind?, headers?, name? }], subtitles?: [{ url, label?, language?, mimeType? }] }` |

- **Item**: `{ id, title, year?, posterUrl?, type?: 'movie' | 'series' }`. `id` bebas, asalkan bisa dipakai lagi di `load()`.
- **quality** bisa berupa angka tinggi gambar (`720`) atau teks (`'720p'`, `'4K'`). Server memakainya untuk pilihan kualitas di aplikasi (Asli/1080p/720p/480p).
- **kind** otomatis bernilai `hls` untuk URL `.m3u8`. Selain itu dianggap file biasa (MP4, MKV, WebM).
- Hanya link `http(s)://` yang dipakai.

| Helper `mrstream.*` | Keterangan |
|---|---|
| `get(url, { headers })` | GET, mengembalikan teks. Error kalau status bukan 2xx |
| `getJson(url, { headers })` | GET lalu `JSON.parse` |
| `request(url, { method, headers, body })` | Mengembalikan `{ ok, status, url, headers, text }` |
| `parseHtml(html)` | cheerio: `$('selector').text()`, `.attr()`, `.map().get()`, dst. |
| `log(...)` / `console.log(...)` | Tercatat di log server dengan awalan `[ext nama]` |

Global yang tersedia: `URL`, `URLSearchParams`, `TextEncoder`, `TextDecoder`, `atob`, `btoa`, `setTimeout`.
**Tidak tersedia**: `require`, `process`, akses file, dan `eval`.

Batasan bawaan:
- Setiap panggilan fungsi maksimal 30 detik.
- Setiap request maksimal 20 detik dan 10 MB.
- Memuat file extension maksimal 2 detik.
- Link dari `loadLinks` disimpan selama 2 menit, supaya semua anggota room memakai hasil yang sama.

> Pemisahan konteks ini (Node `vm`) menjaga extension tetap rapi, tetapi **bukan sandbox keamanan**.
> Extension yang berniat jahat tetap bisa keluar dari pembatasan ini. Itu sebabnya: pasang hanya dari sumber yang dipercaya.

### Menerbitkan repository

Buat tiga file dan unggah ke tempat yang bisa diakses lewat `https://`, misalnya repo GitHub **publik** (pakai URL *raw*):

`repo.json`
```json
{
  "name": "Repo Saya",
  "description": "Extension buatan saya",
  "manifestVersion": 1,
  "pluginLists": ["plugins.json"]
}
```

`plugins.json`
```json
[
  {
    "name": "Sumber Saya",
    "internalName": "sumber-saya",
    "url": "my-source.js",
    "version": 1,
    "apiVersion": 1,
    "status": 1,
    "authors": ["kamu"],
    "description": "Penjelasan singkat",
    "language": "id",
    "tvTypes": ["Movie", "TvSeries"],
    "iconUrl": "https://…/icon.png"
  }
]
```

- URL relatif (`plugins.json`, `my-source.js`) dibaca relatif terhadap file yang menyebutnya.
- **Naikkan `version`** setiap kali kamu mengubah file `.js`, supaya tombol *Perbarui* muncul.
- `internalName` hanya boleh berisi huruf, angka, `-`, dan `_`.
- `status` mengikuti CloudStream: `0` mati, `1` normal, `2` lambat, `3` beta.
- `apiVersion` saat ini `1`.

Lalu tambahkan URL raw `repo.json` di aplikasi, misalnya `https://raw.githubusercontent.com/kamu/repo-saya/main/repo.json`.

### Mencoba extension tanpa aplikasi

```bash
cd server
node -e '
import("./src/extensions/runtime.js").then(async ({ loadExtension }) => {
  const fs = await import("node:fs");
  const p = loadExtension(fs.readFileSync(process.argv[1], "utf8"), { internalName: "tes" });
  console.log(await p.search("chaplin"));
});' ../extensions/internet-archive.js
```

### Di mana extension disimpan
- Extension yang dipasang dan daftar repository tersimpan di `server/data/extensions/` (Windows: `C:\MR-Stream\server\data\extensions`). Pada Docker, lokasinya di volume `extensions-data`.
- Repository bawaan dibaca dari folder `extensions/` di repo ini.
- Untuk menghapus semua extension: hapus folder data tadi, lalu restart server.
