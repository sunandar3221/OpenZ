# Changelog — OpenZ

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
