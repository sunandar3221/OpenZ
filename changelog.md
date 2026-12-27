# Changelog — OpenZ

## 2.3.3 — 2026-12-27

Rilis **OpenZ 2.3.3** menambahkan tombol **Bagikan** pada menu sheet file dan multi-select.

### Fitur Bagikan (Share)
- Menambahkan tombol **Bagikan** (`Share`) di `FileTapBottomSheet` (termasuk APK, arsip, dan file biasa), `ItemContextBottomSheet` (tekan lama pada file), dan `SelectionActionsBottomSheet` (berbagi satu atau banyak file sekaligus).
- Mendukung penuh file lokal, folder terlindungi Shizuku, folder SAF, serta entri di dalam arsip (termasuk arsip ber-kata sandi).
- Menggunakan `ACTION_SEND` untuk 1 file dan `ACTION_SEND_MULTIPLE` untuk banyak file lengkap dengan `ClipData` agar izin baca URI diteruskan ke aplikasi tujuan.
- Menambahkan terjemahan `share` untuk 5 bahasa (`EN`, `ID`, `JA`, `KO`, `ES`) beserta unit test.

## 2.3.2 — 2026-12-27

Rilis **OpenZ 2.3.2** menghadirkan mode pemilih folder tujuan ekstrak interaktif bergaya ZArchiver.

### Pemilih Folder Tujuan Ekstrak Interaktif
- Mengganti dialog teks `ExtractDialog` dengan layar penjelajahan folder tujuan langsung saat tombol **Ekstrak** ditekan (baik dari menu tap file maupun multi-select).
- Menambahkan toolbar khusus `ExtractDestinationTopBar` dengan tombol batal (`X`), dropdown folder/storage, tombol tambah folder baru (`+`) di folder tujuan, tombol view/sort, menu overflow ringkas, serta garis aksen ungu tipis di bawah toolbar.
- Menambahkan FAB bulat panah ganda ke bawah untuk mengonfirmasi ekstraksi ke folder yang sedang dibuka, dan menampilkan toast **Pilih folder tujuan** (diterjemahkan dalam 5 bahasa: `EN`, `ID`, `JA`, `KO`, `ES`).
- Mendukung penuh tujuan lokal, Shizuku (`Android/data`), dan folder SAF, lengkap dengan retry kata sandi (melanjutkan dari arsip yang gagal), dialog **Replace / Konflik**, dan perlindungan cache `pendingExtract`.

## 2.3.1 — 2026-12-26

Rilis perbaikan **OpenZ 2.3.1** menyelesaikan bug penghapusan file di folder SAF, kegagalan ekstraksi arsip (termasuk 7Z solid & TAR), kegagalan kata sandi ZIP/7Z/RAR, serta menambahkan dialog **Ganti / Replace** lengkap di folder SAF maupun lokal.

### Perbaikan SAF & Penyimpanan
- Memperbaiki bug di mana menghapus (`deleteSingle`) dan menyalin/memotong (`copySingle`) item di folder SAF gagal karena dipanggil sebagai path lokal (`content://...`).
- Memperbaiki `SafStore.delete` (penghapusan folder rekursif, fallback `DocumentsContract.removeDocument`, pengecekan `!exists`, dan bug operator Elvis) serta `SafStore.rename`.
- Memperbaiki `SafStore.openOutput` / `overwriteStream` dengan prioritas mode `"wt"`/`"rwt"` agar penimpaan file tidak meninggalkan sisa byte lama.
- Memperbaiki `CompressDialog`, `compress`, dan `quickCompress` agar mendukung sumber dan tujuan SAF (tidak lagi membungkus URI `content://` dengan `File(...)`).
- Memperbaiki `exportSelection`, `openEntryAsText`, navigasi tombol kembali (`hasParent`) di SAF, thumbnail gambar SAF di `FileIcons.kt`, dan menyembunyikan strip statistik lokal serta opsi Favorit yang tidak berlaku di SAF.
- Memperbaiki `syncModifiedArchive` sehingga perubahan pada arsip ZIP yang dibuka dari SAF atau melalui Shizuku (edit teks, tambah file, hapus entri) ikut tersimpan ke file asalnya.
- Memperbaiki `OpenZDocumentsProvider.isChildDocument` agar tidak salah mencocokkan prefix folder serupa.

### Menu Ganti / Replace (Konflik File & Folder)
- Menambahkan dialog konflik lengkap (**Timpa / Gabung & Timpa**, **Lewati**, **Bersebelahan**, **Batal**, dan centang **Terapkan ke semua**) dengan terjemahan di 5 bahasa (`EN`, `ID`, `JA`, `KO`, `ES`).
- Mengintegrasikan `ConflictAction` ke engine Rust (`zip`, `7z`, `rar`, `tar`) dan operasi Kotlin (`FileOps.copyOrMove`, `SafStore.copy*`, `ArchiveService.extract`/`extractSelected`, `newFile`, `compress`, `quickCompress`).
- Menyembunyikan sementara `ProgressDialog` saat dialog konflik tampil agar tombol dapat ditekan dengan jelas, serta menjaga clipboard dan file sumber ketika operasi dibatalkan atau dilewati.

### Perbaikan Ekstraksi & Kata Sandi Arsip
- Menulis ulang ekstraksi `7z` menggunakan `BlockDecoder` sehingga blok *solid* tetap sejajar saat mengekstrak satu/beberapa entri, dan error baca dibedakan dari error tulis.
- Menambahkan fitur codec `bzip2`, `zstd`, `lzma` pada `zip` serta `deflate`, `lz4`, `zstd` pada `sevenz-rust2`.
- Membungkus callback JNI (`on_progress`, `is_cancelled`, `on_conflict`) dan pembacaan array string dalam `with_local_frame` untuk mencegah *JNI local reference leak* pada arsip besar.
- Memperbaiki pemetaan error kata sandi pada `zip` (`ZipError::Io` kini mempertahankan pesan error asli), `sevenz-rust2` (`PasswordRequired`/`MaybeBadPassword`/`ChecksumVerificationFailed`), dan `unrar` (guard karakter `\0` pada kata sandi serta deteksi `is_encrypted` yang akurat tanpa false positive pada file rusak).
- Memperbaiki cache arsip SAF agar tidak terhapus saat dialog kata sandi muncul atau saat aplikasi di-resume; kunci cache pratinjau/teks kini berbasis hash path entri agar file bernama sama di folder berbeda tidak bertabrakan.
- Memperbaiki `tar_engine` (normalisasi `./`, lewati symlink/entry khusus, dukungan *single-stream* pada `extract_selected`, dan penerusan level kompresi) serta `zip_engine.delete_entries` agar ikut menghapus seluruh isi subdirektori.
- Memperbaiki `ArchiveFormat.detectByMagic` (deteksi `PK\x07\x08` dan header `ustar` offset 257), normalisasi & deduplikasi `archiveEntries`, `installSplitBundle` (tidak melepas `BroadcastReceiver` saat `STATUS_PENDING_USER_ACTION`), serta menyelaraskan versi `AboutDialog` menjadi `2.3.1`.

### Lain-lain
- Mengganti `substringBeforeLast('.')` dengan `ArchiveFormat.stripExtension(...)` pada nama folder ekstrak default.
- Menambahkan opsi `Delete` untuk arsip ZIP di bottom sheet konteks dan melokalkan label aksi yang sebelumnya hardcoded.
- Menambahkan unit test Rust dan Kotlin untuk seluruh perbaikan utama.

## 2.3.0 — 2026-12-24

Rilis **OpenZ 2.3.0** memigrasikan seluruh perubahan dan fitur terbaru dari `OpenZ-Unstable` ke `OpenZ` Stable sambil mempertahankan identitas (`org.openz`), ikon asli, dan kompatibilitas pengaturan versi stabil.

### Engine Arsip Native Rust
- Memigrasikan mesin arsip ke **native Rust via JNI** (`openz_engine` — `libopenz_engine.so`) untuk 4 arsitektur Android (`arm64-v8a`, `armeabi-v7a`, `x86_64`, `x86`), menggantikan `zip4j`, `commons-compress`, `junrar`, dan `libarchive` di APK.
- Menghubungkan `unrar` dengan `libc++` statis (`CXXSTDLIB=c++_static`) serta pengecekan otomatis `readelf` di GitHub Actions agar tidak ada dependensi runtime `libc++`/`libstdc++` maupun simbol `_Z*` yang hilang.

### Dukungan Format Arsip Baru
- **ZSTD** (`.zst`, `.tar.zst`, `.tzst`) — buat & ekstrak.
- **LZ4** (`.lz4`, `.tar.lz4`) — buat & ekstrak.
- **ZIP Deflate64** — dukungan dekompresi Deflate64.
- **7Z AES-256** — dukungan enkripsi kata sandi saat membuat arsip 7Z.
- **RAR4 & RAR5** — dukungan buka & ekstrak (termasuk RAR ber-kata sandi) via `unrar`.
- Menambahkan MIME type `application/zstd`, `application/x-zstd`, dan `application/x-lz4` pada intent filter di `AndroidManifest.xml`.

### Perbaikan "Open with OpenZ" & Import URI
- Memperbaiki race condition saat cold-start pada intent `ACTION_VIEW` / `ACTION_SEND`.
- Melewati layar onboarding otomatis ketika dibuka lewat intent eksternal.
- Meningkatkan import `content://` URI dengan deteksi nama, ekstensi dari MIME type, dan fallback magic-byte.
- Menambahkan guard `Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY` agar intent lama tidak diproses ulang saat dibuka dari Recents.

### Auto-Refresh Folder
- Menambahkan pemantauan perubahan isi folder secara otomatis dengan `FileObserver`.
- Menyegarkan ulang isi folder saat aplikasi kembali aktif (`onResume` / `onPause`).

### Kompatibilitas & Stabilitas SAF / Cache
- Mempertahankan `vm.openWithEntry(entry)` di `OpenZApp.kt` untuk file di folder SAF.
- Mempertahankan key SharedPreferences `auto_clean_cache` dan terjemahan `AppStrings.kt` versi stabil.
- Mempertahankan nama aplikasi `OpenZ`, package `org.openz`, dan ikon asli `#141414` / `#FF8F00`.

## 2.0.0 — 2026-12-20

Rilis **OpenZ 2.0.0** membawa peningkatan performa UI, perbaikan penuh untuk operasi file di folder SAF (tanpa perlu Shizuku), dan fitur pembersihan cache otomatis.

### Peningkatan Performa UI
- **Scroll lebih halus & bebas lag**:
  - Membungkus pembacaan scroll state pada `FastScrollbar` dengan `ListFastScrollbar` dan `GridFastScrollbar` menggunakan `derivedStateOf` serta loop perhitungan tinggi item tanpa alokasi list baru.
  - Auto-hide scrollbar kini hanya di-key pada `(isDragging, isScrollInProgress)` sehingga tidak me-restart efek di setiap piksel scroll.
  - Membungkus kondisi tampil `StorageInfoStrip` saat pull-to-refresh dengan `derivedStateOf`.
  - Menambahkan `contentType = { it.kind }` pada `LazyVerticalGrid`.
  - Mengubah `EntryRow` dan `EntryGridItem` agar menerima `(FsEntry) -> Unit` langsung serta me-memoize `metaText` dan `dateText` dengan `remember`.
  - Di `FileIcons.kt`, memindahkan `SPLIT_APK_EXTS` ke top-level dan me-memoize `ext` serta `ImageRequest`.
  - Mengoptimalkan `BrowserUiState.selection` agar langsung mengembalikan `emptyList()` saat tidak ada item dipilih, serta memperbesar batch flush `missingDirCounts` (25 → 60) dan `probeArchives` (10 → 25).

### Perbaikan SAF (Storage Access Framework)
- **Install APK, buka, dan ekstrak arsip di folder SAF tanpa Shizuku**:
  - Meningkatkan `SafStore.copyToCache` dengan buffer 128 KB (`FileOps.DEFAULT_BUFFER`), dukungan progress callback, dan pembatalan (cancel) yang otomatis menghapus file sementara.
  - `installPackage` kini menyalin `.apk` dan split bundle (`.xapk`/`.apks`/`.apkm`) dari SAF ke cache terlebih dahulu sebelum membuka Package Installer.
  - `openArchive`, `click`, dan `openWithEntry` kini menangani file SAF langsung dari cache tanpa jatuh ke Shizuku.
  - `extractEntryHere` dan `extractEntryToSubfolder` pada folder SAF kini mengekstrak ke folder sementara `saf-extract` lalu menyalin balik hasilnya ke folder SAF tujuan.
- **Perbaikan error `"Another operation is running"` di folder SAF**:
  - Memisahkan logika pembukaan arsip ke `openArchiveInTask(...)` sehingga tidak ada lagi nested `startTask` saat membuka arsip dari folder SAF.
- **Judul & subjudul Top Bar di folder SAF**:
  - `BrowserTopBar` kini menampilkan nama folder aktif SAF dan jalur induknya (`SAF/...`) alih-alih path lokal lama.
- **Jumlah item subfolder di folder SAF**:
  - Menambahkan `SafStore.countChildren(...)` yang menghitung isi subfolder secara ringan menggunakan satu kolom projection, lalu memperbarui `childCount` secara bertahap di background (batch 20 folder).

### Manajemen Cache
- **Auto-clean cache & pengaturan baru**:
  - Menambahkan `"saf-extract"` dan `"archcopy"` ke `CacheCleaner.EPHEMERAL_DIRS`.
  - Menambahkan `CacheCleaner.pruneOpenedAndTemp(...)` untuk membersihkan file sementara tanpa menyentuh file arsip, teks, atau preview yang sedang aktif.
  - Otomatis membersihkan cache sementara saat aplikasi kembali aktif (`onResume`) dan saat menutup arsip (`closeArchive`).
  - Menambahkan opsi pengaturan **Auto-clean cache** (aktif secara default) di Settings tepat di atas tombol *Clear cache*, lengkap dengan terjemahan Bahasa Indonesia, Inggris, Jepang, Korea, dan Spanyol.
