# RenderLokal

**Render video langsung di HP Android, tanpa server.**

RenderLokal adalah aplikasi Android untuk me-render paket video berbentuk
file ZIP menjadi MP4, sepenuhnya di HP pengguna. Aplikasi memakai hardware
encoder HP (MediaCodec AVC + MediaMuxer), jadi tidak ada upload paket,
tidak ada antrean server, dan tidak ada biaya render.

Cocok untuk alur kerja AI: AI membuat cerita dan mengemasnya sebagai satu
file ZIP, pengguna mengunduh ZIP itu, lalu RenderLokal yang me-render
videonya di HP.

- Versi: **1.0** · package `com.minz.render` · Android 6.0+
- Lisensi: [MIT](LICENSE)

## Screenshot

| Render berjalan | Render berhasil |
|---|---|
| ![Render berjalan](docs/screenshots/render-berjalan.png) | ![Render berhasil](docs/screenshots/render-berhasil.png) |

Contoh di atas: video cerita 97,8 detik, 1080×1920, 24 fps, 2.347 frame,
selesai dirender di HP dalam 4 menit 59 detik. Selama render, aplikasi
menampilkan pratinjau, waktu berjalan, estimasi sisa waktu (ETA),
kecepatan frame/detik, dan log proses yang bisa digeser untuk diperiksa.

## Fitur

- **Impor paket ZIP** — satu ZIP = satu video.
- **Tiga mode render**:
  - **3D Three.js** — `engine.html` mandiri dijalankan di WebView GPU HP,
    frame diambil per waktu secara deterministik.
  - **glTF/GLB Blender** — model dan animasi hasil export Blender
    dimainkan oleh player Three.js + GLTFLoader yang dibundel offline.
  - **2D** — adegan dari `manifest.json` digambar dengan Canvas.
  - Folder `frames/` berisi gambar berurutan juga diterima.
- **Pilihan hanya dua**: resolusi (720×1280 / 1080×1920 portrait,
  1280×720 / 1920×1080 landscape) dan frame rate (24/30/60 fps).
  Nilai bawaan mengikuti manifest paket.
- **Render di background** — foreground service, notifikasi progres
  dengan ETA dan tombol batal, serta wake lock. Aplikasi boleh
  diminimalkan selama render.
- **Log proses di aplikasi** — impor, validasi, encoder, progres frame,
  dan penyebab kegagalan tampil jelas. Log juga tersimpan di samping MP4.
- **Hasil tegas** — banner RENDER BERHASIL / GAGAL / DIBATALKAN, MP4
  tersimpan di `Movies/RenderLokal` dan muncul di galeri.
- **Material You (Material 3)** — warna dinamis mengikuti wallpaper di
  Android 12+, sudut membulat, tombol pill, dan kartu tonal.
- **Tema Auto / Terang / Gelap** lewat tiga ikon di top bar, plus
  **switch bahasa EN/ID** (default Inggris). Pilihan tersimpan di perangkat.
- **Cek update** — otomatis saat aplikasi dibuka dan manual lewat tombol
  **CEK UPDATE**, berdasarkan `version.json` di repo ini.

## Cara pakai

1. Unduh file ZIP paket render.
2. Buka RenderLokal, ketuk **IMPOR PAKET ZIP**, pilih ZIP-nya.
3. Pilih resolusi dan frame rate.
4. Ketuk **RENDER**, pantau progres dan log-nya.
5. Selesai — buka atau bagikan videonya langsung dari aplikasi.

## Install

Unduh `RenderLokal.apk` dari halaman
[Releases](https://github.com/minz666/RenderLokal/releases), lalu buka
file-nya. Karena APK dibagikan langsung di luar Play Store, Android akan
meminta izin *install aplikasi tidak dikenal* untuk aplikasi yang membuka
APK — izinkan, install, selesai. Izin itu boleh dimatikan lagi setelahnya.

Di Android 13+, aplikasi meminta izin notifikasi untuk progres render
background. Tanpa izin itu render tetap jalan, hanya notifikasinya tidak
tampil.

## Format paket

```
paket-render.zip
├── manifest.json   judul, mode, durasi, resolusi/fps bawaan, audio
├── audio.m4a       audio final (AAC)
└── engine.html     mode 3D — atau model.glb untuk mode glTF
```

Spesifikasi lengkap, termasuk kontrak JavaScript mode 3D
(`window.RenderLokal3D.init/renderFrame`), bentuk adegan mode 2D, dan
panduan export Blender, ada di [FORMAT-PAKET.md](FORMAT-PAKET.md).

## Perintah untuk AI / Muse lain

Salin blok ini ke AI yang membuat cerita, supaya paket yang dikirimnya
langsung sesuai format RenderLokal:

```text
Mulai sekarang, setiap selesai membuat cerita/animasi, jangan render
videonya. Kirim ke saya satu file ZIP paket render yang sesuai format
aplikasi RenderLokal saya, dengan struktur persis ini:

paket-render.zip
├── manifest.json
├── engine.html
└── audio.m4a

manifest.json isinya:
{
  "title": "Judul Cerita",
  "mode": "3d",
  "entry": "engine.html",
  "width": 1080,
  "height": 1920,
  "fps": 24,
  "bitrate": 16000000,
  "duration": 40.0,
  "audio": "audio.m4a"
}

Syarat engine.html:
1. Satu file HTML mandiri (self-contained). Semua JavaScript, Three.js,
   font, story JSON, dan aset harus ter-inline di dalam file itu.
   DILARANG memuat apa pun dari internet/CDN — aplikasi memblokir semua
   permintaan jaringan.
2. Harus menyediakan kontrak ini persis:
   window.RenderLokal3D = {
     init: function(width, height, fps) { ... },
     renderFrame: function(t) { ... }
   }
3. init(width, height, fps) menyiapkan canvas persis ukuran width x
   height yang diberikan aplikasi.
4. renderFrame(t) menggambar frame pada waktu t detik secara
   deterministik (frame yang sama untuk t yang sama, tidak bergantung
   jam dinding/requestAnimationFrame), lalu mengembalikan data URL
   JPEG dari canvas, contoh:
   return canvas.toDataURL('image/jpeg', 0.92);
5. Subtitle, badge nama pembicara, dan kartu judul digambar di dalam
   canvas, bukan elemen HTML di luar canvas.
6. duration di manifest harus sama dengan durasi audio dan akhir
   adegan terakhir.
7. audio.m4a berisi suara karakter + BGM + SFX final yang sudah dimix
   (SFX jauh di bawah suara), format AAC.
8. Nama karakter dan bajunya harus identitas baru, bukan nama/outfit
   karakter asli dari kit/channel mana pun.
9. Jangan sertakan folder frames/ berisi ribuan gambar. Cukup
   engine.html + manifest.json + audio.m4a.
10. Setelah ZIP jadi, sebutkan judul, durasi, fps, resolusi, dan
    ukuran ZIP-nya. Saya yang akan render sendiri di HP.
```

Kalau AI-nya tidak bisa mode 3D, alternatifnya mode adegan 2D: manifest
tanpa `mode`/`entry`, tapi wajib ada `scenes` berisi daftar adegan
`{start, end, bg, sign, speaker, subtitle, characters, props}` — yang
penting `scenes` tidak boleh kosong. Detailnya di
[FORMAT-PAKET.md](FORMAT-PAKET.md).

## Privasi

- Tanpa akun dan tanpa iklan.
- Paket ZIP dan MP4 hasil **tidak pernah diupload** — render sepenuhnya
  lokal, dan engine 3D di dalam paket diblokir jaringannya.
- Cek update hanya mengambil `version.json` dari repo ini.
- Statistik pengguna anonim: maksimal 1x sehari aplikasi mengirim UUID
  acak yang dibuat lokal, versi aplikasi, dan kata `"android"` ke server
  pemilik untuk menghitung total pengguna. Tanpa nama, email, lokasi,
  atau isi paket; server tidak menyimpan alamat IP.

## Build dari source

Tanpa Gradle dan tanpa Android SDK Google, cukup paket open-source Ubuntu:

```bash
sudo apt install default-jdk-headless aapt apksigner zipalign \
  dalvik-exchange libandroid-23-java
./build.sh
```

Hasilnya `RenderLokal.apk` di root proyek.

Versi aplikasi (`versionCode` dan `versionName`) cukup diubah di satu tempat:
`version.json`. `build.sh` otomatis mengisi manifest dan `BuildInfo.java`.

## Catatan

Kecepatan render tergantung GPU dan hardware encoder HP. Render panjang
bisa melambat karena panas, dan HP dengan penghemat baterai agresif
mungkin perlu memberi pengecualian baterai untuk RenderLokal. Menyapu
aplikasi dari recents akan menghentikan render yang berjalan.

Riwayat versi: [CHANGELOG.md](CHANGELOG.md)
