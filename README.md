# OpenZ

Arsip manager untuk Android dengan tampilan dan alur kerja bergaya ZArchiver,
ditulis ulang dari nol sebagai perangkat lunak bebas (GPL-3.0).

- Bahasa: Kotlin + Jetpack Compose (Material 3, tema gelap/AMOLED)
- Mesin arsip: native Rust via JNI (`openz_engine`: `zip` + Deflate64/AES,
  `sevenz-rust2` + AES-256, `tar`, `flate2`, `bzip2`, `lzma-rust2`, `zstd`,
  `lz4_flex`, `unrar` dengan `libc++` statis)
- `minSdk 26`, `targetSdk 35`
- Build **hanya** lewat GitHub Actions — tidak perlu Android SDK di mesin lokal

## Build

Push ke `main`/`master` atau jalankan workflow manual:

```
Actions -> Android CI -> Run workflow
```

Repo ini sengaja tidak menyertakan `gradle-wrapper.jar`; CI menyediakan Gradle 8.9
lewat `gradle/actions/setup-gradle`, jadi build tidak butuh Android SDK di lokal.

Artefak `openz-apks` berisi:

| File | Keterangan |
| --- | --- |
| `app-debug.apk` | OpenZ debug, langsung bisa di-install |
| `app-release.apk` | OpenZ release (R8), signed dengan release key jika secrets tersedia |

Build release kini mengaktifkan R8 (`isMinifyEnabled` + `isShrinkResources`).
Kalau secrets signing tidak diisi, APK release ditandatangani dengan debug key
supaya tetap bisa di-install — konsekuensinya, mengganti ke build ber-key rilis
nantinya butuh uninstall dulu.

Tag `v*` otomatis membuat GitHub Release dengan APK terlampir.

### Signing (opsional)

Tambahkan repository secrets berikut; CI akan meng-import keystore sebelum build:

```
OPENZ_KEYSTORE_BASE64   # base64 dari file .jks
OPENZ_KEYSTORE_PASSWORD
OPENZ_KEY_ALIAS
OPENZ_KEY_PASSWORD
```

Tanpa secrets, build tetap sukses: APK release ditandatangani dengan debug key.
Untuk build lokal (tidak disarankan di repo ini), buat `keystore.properties`
dengan kunci `OPENZ_KEYSTORE_PATH`, `OPENZ_KEYSTORE_PASSWORD`, `OPENZ_KEY_ALIAS`,
`OPENZ_KEY_PASSWORD`.

## Fitur

Browser berkas:

- Daftar berkas/folder dengan ikon per tipe, ukuran, tanggal, rasio kompresi
- Thumbnail gambar langsung di daftar berkas
- Breadcrumb path yang bisa diklik (termasuk di dalam arsip)
- Multi-select (tekan lama), pilih semua, filter nama
- Salin / pindah / hapus / ganti nama / folder baru, clipboard internal
- Urut berdasarkan nama, ukuran, tanggal, tipe (naik/turun), folder selalu di atas
- Tampilkan berkas tersembunyi, tema AMOLED, konfirmasi hapus
- Pemilih storage (internal, SD card, `/`, `/data` bila Shizuku aktif),
  akses penuh via `MANAGE_EXTERNAL_STORAGE`
- Buka berkas dengan aplikasi lain lewat `FileProvider`
- "Open with OpenZ" untuk arsip maupun berkas lain dari file manager / notifikasi unduhan
- "Open file…" (`ACTION_OPEN_DOCUMENT`) dan "Save a copy…" (`ACTION_CREATE_DOCUMENT`)
  untuk berkas dari aplikasi lain yang hanya memberi `content://`
- Auto-refresh isi folder saat terjadi perubahan berkas (`FileObserver`) dan saat aplikasi kembali aktif (`onResume`)

Arsip:

- Buat: ZIP, 7Z, TAR, TAR.GZ, TAR.BZ2, TAR.XZ, TAR.ZST, TAR.LZ4, GZ, BZ2, XZ, ZST, LZ4
- Ekstrak: ZIP (termasuk Deflate64), TAR (+gz/bz2/xz/zst/lz4), 7Z, RAR4, RAR5, GZ, BZ2, XZ, ZST, LZ4
- Ekstrak ke folder saat ini atau folder tujuan pilihan
- Jelajah isi arsip, buka satu berkas (ekstrak ke cache lalu `ACTION_VIEW`)
- Preview gambar di dalam arsip, video dibuka di pemutar bawaan
- Kata sandi: ZIP (ZipCrypto/AES), 7Z (AES-256 saat buat & ekstrak), RAR4/RAR5 (ekstrak via `unrar`)
- AES-256 ZIP/7Z encryption (`Pro`), level kompresi 0–9, UTF-8 nama berkas
- Proteksi zip-slip: setiap entry divalidasi sebelum menyentuh filesystem
- Progres + tombol batal untuk setiap operasi (`viewModelScope` + `AtomicBoolean`)

Privileged access (opsional, Shizuku):

- Status dan tombol izin Shizuku ada di Settings, plus "Test shell access" yang
  melaporkan versi Shizuku, hasil bind user service, jumlah isi `Android/data`,
  dan hasil uji tulis
- Membaca folder yang ditolak ke aplikasi biasa (`Android/data`, `Android/obb`, `/data`)
  lewat user service yang berjalan di proses shell/root
- **Menulis balik** ke path tersebut: ekstrak arsip, salin/pindah, hapus, ganti nama,
  buat folder, dan simpan hasil edit teks dikirim lewat user service (`openWrite`,
  `makeDirs`, `delete`, `rename`, `exists`) ketika proses aplikasi ditolak
- Arsip yang dikompres ke folder terproteksi dibangun di cache dulu, lalu disalin
  ke tujuan lewat shell
- User service di-bind lebih awal dan diberi jeda 15 detik, supaya proses pertama
  tidak gagal karena timeout saat Shizuku baru menyalakan service
- Berkas yang tidak bisa dibuka langsung disalin ke cache dulu, lalu dibuka normal
- Tanpa Shizuku semuanya tetap jalan untuk storage yang diizinkan Android

## Teks: penampil dan editor bawaan

Sejak 1.2.0 penampil dan editor teks menyatu di dalam aplikasi (aplikasi terpisah
"OpenZ Teks" tidak ada lagi):

- Berkas `.txt`, `.md`, `.json`, `.xml`, dll. langsung tampil, termasuk dari dalam arsip
- Penampil: batas 2 MB, monospace, teks bisa diseleksi
- Tombol **Edit** membuka editor penuh: find dengan penanda hasil, wrap/unwrap baris,
  ukuran font, deteksi BOM UTF-8/UTF-16, baca-saja untuk berkas > 2 MB
- Simpan ke berkas asli atau "Save as…" ke `content://` lewat `ACTION_CREATE_DOCUMENT`
- Berkas di folder terproteksi diedit dari salinan cache; setelah **Simpan** isinya
  ditulis balik ke path asli lewat Shizuku
- Tombol **Open with** tetap meneruskan berkas ke editor pihak ketiga bila diinginkan

## Plugin (pihak ketiga)

OpenZ punya API plugin berbasis APK. Developer lain bisa membuat APK yang mengekspor
service dengan action `org.openz.plugin.BIND` dan berbicara lewat interface AIDL
`IPlugin` / `IPluginHost`. API, AIDL, contoh plugin, dan dokumentasinya ada di repo
terpisah: **[OpenZ-Api](https://github.com/sunandar3221/OpenZ-Api)**.

Cara pakai di OpenZ:

- Pasang APK plugin seperti aplikasi biasa, lalu buka menu **⋮ → Plugins**
- Setiap plugin **nonaktif secara default**; menyalakan sakelar berarti Anda
  mengizinkan OpenZ mem-bind dan menjalankan kode plugin tersebut
- Command plugin dijalankan pada berkas yang sedang dipilih, atau pada folder aktif
- Plugin bisa memanggil balik OpenZ: `toast`, `openPath`, `openRead`, `cacheDir`

> **Peringatan keamanan — baca sebelum memakai plugin**
>
> Plugin adalah kode pihak ketiga dari developer lain, bukan bagian dari OpenZ.
> OpenZ **tidak** memverifikasi, mengaudit, menandatangani, atau menjamin isi plugin
> apa pun. Plugin yang aktif dapat membaca berkas yang Anda buka, menyalinnya,
> mengirim data ke jaringan, atau berisi malware.
>
> **Memasang, mengaktifkan, dan memakai plugin sepenuhnya menjadi tanggung jawab
> pengguna, tanpa pengecualian.** Segala kerusakan, kebocoran data, kehilangan berkas,
> atau akibat hukum dari plugin ditanggung pengguna. Jika Anda tidak yakin dengan
> asal-usul sebuah plugin, jangan pasang atau aktifkan.


## Perbedaan yang diketahui

Tidak ada klaim paritas 100%. Yang belum ada di build ini:

- Membuat arsip **RAR** (RAR memang read-only, dan membuatnya butuh binary RAR resmi)
- Split/multi-volume archive saat membuat ZIP
- Root access (superuser) penuh — Shizuku memberi akses level shell, bukan root
- Edit video di dalam arsip; video diekstrak dulu lalu dibuka pemutar eksternal
- Plugin belum bisa menggambar UI di dalam OpenZ; kontraknya berupa command yang
  dipanggil dengan path, lalu plugin memakai `toast`/`openPath`/`openRead`/`cacheDir`

## Lisensi

GNU General Public License v3.0 — lihat [LICENSE](LICENSE).

OpenZ adalah implementasi independen. Proyek ini tidak berafiliasi dengan
ZArchiver atau ZDevs, dan tidak memuat aset, ikon, atau kode dari aplikasi
tersebut. "ZArchiver" adalah merek milik pemiliknya masing-masing.
