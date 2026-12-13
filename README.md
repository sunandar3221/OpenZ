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
| `app-debug.apk` | debug, langsung bisa di-install |
| `app-release.apk` | release, hanya muncul jika secrets signing diisi |
| `app-release-unsigned.apk` | release tanpa signing |

Tag `v*` otomatis membuat GitHub Release dengan APK terlampir.

### Signing (opsional)

Tambahkan repository secrets berikut; CI akan meng-import keystore sebelum build:

```
OPENZ_KEYSTORE_BASE64   # base64 dari file .jks
OPENZ_KEYSTORE_PASSWORD
OPENZ_KEY_ALIAS
OPENZ_KEY_PASSWORD
```

Tanpa secrets, build tetap sukses dan menghasilkan APK unsigned.
Untuk build lokal (tidak disarankan di repo ini), buat `keystore.properties`
dengan kunci `OPENZ_KEYSTORE_PATH`, `OPENZ_KEYSTORE_PASSWORD`, `OPENZ_KEY_ALIAS`,
`OPENZ_KEY_PASSWORD`.

## Fitur

Browser berkas:

- Daftar berkas/folder dengan ikon per tipe, ukuran, tanggal, rasio kompresi
- Breadcrumb path yang bisa diklik (termasuk di dalam arsip)
- Multi-select (tekan lama), pilih semua, filter nama
- Salin / pindah / hapus / ganti nama / folder baru, clipboard internal
- Urut berdasarkan nama, ukuran, tanggal, tipe (naik/turun), folder selalu di atas
- Tampilkan berkas tersembunyi, tema AMOLED, konfirmasi hapus
- Pemilih storage (internal, SD card, `/`), akses penuh via `MANAGE_EXTERNAL_STORAGE`
- Buka berkas dengan aplikasi lain lewat `FileProvider`

Arsip:

- Buat: ZIP, TAR, TAR.GZ, TAR.BZ2, TAR.XZ, GZ, BZ2, XZ
- Ekstrak: ZIP, TAR (+gz/bz2/xz), 7Z, RAR, GZ, BZ2, XZ
- Ekstrak ke folder saat ini atau folder tujuan pilihan
- Jelajah isi arsip, buka satu berkas (ekstrak ke cache lalu `ACTION_VIEW`)
- Kata sandi: ZIP (ZipCrypto/AES), 7Z, RAR
- AES-256 ZIP encryption (`Pro`), level kompresi 0–9, UTF-8 nama berkas
- Proteksi zip-slip: setiap entry divalidasi sebelum menyentuh filesystem
- Progres + tombol batal untuk setiap operasi (`viewModelScope` + `AtomicBoolean`)

## Perbedaan yang diketahui

Tidak ada klaim paritas 100%. Yang belum ada di build ini:

- Membuat arsip **7Z** dan **RAR** (butuh binary 7-Zip; RAR memang read-only)
- **RAR5** belum didukung junrar (RAR4 jalan)
- Split/multi-volume archive saat membuat ZIP
- Root access (superuser) untuk `/data`
- SAF/`content://` (semua akses memakai path filesystem langsung)
- Preview gambar/video di dalam arsip, thumbnail

## Lisensi

GNU General Public License v3.0 — lihat [LICENSE](LICENSE).

OpenZ adalah implementasi independen. Proyek ini tidak berafiliasi dengan
ZArchiver atau ZDevs, dan tidak memuat aset, ikon, atau kode dari aplikasi
tersebut. "ZArchiver" adalah merek milik pemiliknya masing-masing.
