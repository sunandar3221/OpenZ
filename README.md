# OpenZ

Arsip manager untuk Android dengan tampilan dan alur kerja bergaya ZArchiver,
ditulis ulang dari nol sebagai perangkat lunak bebas (GPL-3.0).

- Bahasa: Kotlin + Jetpack Compose (Material 3, tema gelap/AMOLED)
- Mesin arsip: zip4j (ZIP/AES), Apache Commons Compress (TAR, 7Z, GZ/BZ2/XZ), junrar (RAR)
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
| `text-debug.apk` | OpenZ Teks debug, langsung bisa di-install |
| `text-release.apk` | OpenZ Teks release (R8) |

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

Arsip:

- Buat: ZIP, TAR, TAR.GZ, TAR.BZ2, TAR.XZ, GZ, BZ2, XZ
- Ekstrak: ZIP, TAR (+gz/bz2/xz), 7Z, RAR, GZ, BZ2, XZ
- Ekstrak ke folder saat ini atau folder tujuan pilihan
- Jelajah isi arsip, buka satu berkas (ekstrak ke cache lalu `ACTION_VIEW`)
- Preview gambar di dalam arsip, video dibuka di pemutar bawaan
- Kata sandi: ZIP (ZipCrypto/AES), 7Z, RAR
- AES-256 ZIP encryption (`Pro`), level kompresi 0–9, UTF-8 nama berkas
- Proteksi zip-slip: setiap entry divalidasi sebelum menyentuh filesystem
- Progres + tombol batal untuk setiap operasi (`viewModelScope` + `AtomicBoolean`)

Privileged access (opsional, Shizuku):

- Status dan tombol izin Shizuku ada di Settings, plus "Test shell access" yang
  melaporkan versi Shizuku, hasil bind user service, dan jumlah isi `Android/data`
- Membaca folder yang ditolak ke aplikasi biasa (`Android/data`, `Android/obb`, `/data`)
  lewat user service yang berjalan di proses shell/root
- User service di-bind lebih awal dan diberi jeda 15 detik, supaya proses pertama
  tidak gagal karena timeout saat Shizuku baru menyalakan service
- Berkas yang tidak bisa dibuka langsung disalin ke cache dulu, lalu dibuka normal
- Tanpa Shizuku semuanya tetap jalan untuk storage yang diizinkan Android

## Penampil teks bawaan

- Berkas `.txt`, `.md`, `.json`, `.xml`, dll. langsung tampil di OpenZ, termasuk
  yang berasal dari dalam arsip — tidak perlu aplikasi kedua
- Batas tampilan 2 MB, monospace, teks bisa diseleksi
- Tombol "Open with" meneruskan berkas ke OpenZ Teks (bila terpasang) atau editor lain

## OpenZ Teks

Modul `:text`, aplikasi terpisah (paket `org.openz.text`, label "OpenZ Teks"):

- Buka/sunting teks, deteksi BOM UTF-8/UTF-16, fallback UTF-8
- Find dengan penanda jumlah hasil, lompat ke hasil berikutnya
- Wrap/unwrap baris, ukuran font, mode baca-saja untuk berkas > 2 MB
- Simpan ke `content://` (lewat `ACTION_CREATE_DOCUMENT`) atau ke path file
- Menerima `ACTION_VIEW` / `ACTION_EDIT` / `ACTION_SEND` untuk `text/*`,
  `application/json`, `application/xml`, dan sejenisnya
- OpenZ membuka teks di penampil bawaan; "Open with" meneruskan ke OpenZ Teks,
  jadi editor ini tetap berguna untuk menyunting dan menyimpan

## Perbedaan yang diketahui

Tidak ada klaim paritas 100%. Yang belum ada di build ini:

- Membuat arsip **7Z** dan **RAR** (butuh binary 7-Zip; RAR memang read-only)
- **RAR5** belum didukung junrar (RAR4 jalan)
- Split/multi-volume archive saat membuat ZIP
- Root access (superuser) penuh — Shizuku memberi akses level shell, bukan root
- Menulis balik ke path sistem lewat Shizuku (yang tersedia: daftar, baca, salin ke cache)
- Edit video di dalam arsip; video diekstrak dulu lalu dibuka pemutar eksternal

## Lisensi

GNU General Public License v3.0 — lihat [LICENSE](LICENSE).

OpenZ adalah implementasi independen. Proyek ini tidak berafiliasi dengan
ZArchiver atau ZDevs, dan tidak memuat aset, ikon, atau kode dari aplikasi
tersebut. "ZArchiver" adalah merek milik pemiliknya masing-masing.
