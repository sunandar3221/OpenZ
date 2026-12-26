package org.openz.core.archive

/**
 * Archive formats OpenZ can read and/or write.
 *
 * Read and write support is backed by the native Rust engine (`openz_engine` via JNI).
 */
enum class ArchiveFormat(
    val label: String,
    /** Default suffix appended to a new archive name. */
    val extension: String,
    val canCreate: Boolean
) {
    ZIP("ZIP", "zip", true),
    SEVEN_ZIP("7Z", "7z", true),
    TAR("TAR", "tar", true),
    TAR_GZ("TAR.GZ", "tar.gz", true),
    TAR_BZ2("TAR.BZ2", "tar.bz2", true),
    TAR_XZ("TAR.XZ", "tar.xz", true),
    TAR_ZST("TAR.ZST", "tar.zst", true),
    TAR_LZ4("TAR.LZ4", "tar.lz4", true),
    GZIP("GZ", "gz", true),
    BZIP2("BZ2", "bz2", true),
    XZ("XZ", "xz", true),
    ZSTD("ZST", "zst", true),
    LZ4("LZ4", "lz4", true),
    RAR("RAR", "rar", false);

    val isTar: Boolean
        get() = this == TAR || this == TAR_GZ || this == TAR_BZ2 || this == TAR_XZ ||
            this == TAR_ZST || this == TAR_LZ4

    /** Single-file compressors (no container, no entry names). */
    val isSingleStream: Boolean
        get() = this == GZIP || this == BZIP2 || this == XZ || this == ZSTD || this == LZ4

    val creatable: Boolean
        get() = canCreate

    /** ZIP and 7Z creation support AES-256 encryption. */
    val encryptable: Boolean
        get() = this == ZIP || this == SEVEN_ZIP

    companion object {
        val createFormats: List<ArchiveFormat> =
            entries.filter { it.canCreate && !it.isSingleStream && it != RAR }

        fun supportedCreateLabel(): String = createFormats.joinToString(", ") { it.label }

        /** Detects the format from a file name. Extension match is case-insensitive. */
        fun detect(fileName: String?): ArchiveFormat? {
            if (fileName.isNullOrBlank()) return null
            val n = fileName.lowercase()
            return when {
                n.endsWith(".tar.gz") || n.endsWith(".tgz") -> TAR_GZ
                n.endsWith(".tar.bz2") || n.endsWith(".tbz2") || n.endsWith(".tbz") -> TAR_BZ2
                n.endsWith(".tar.xz") || n.endsWith(".txz") -> TAR_XZ
                n.endsWith(".tar.zst") || n.endsWith(".tzst") -> TAR_ZST
                n.endsWith(".tar.lz4") -> TAR_LZ4
                n.endsWith(".tar") -> TAR
                n.endsWith(".zip") || n.endsWith(".jar") || n.endsWith(".apk") ||
                    n.endsWith(".xapk") || n.endsWith(".apks") || n.endsWith(".apkm") ||
                    n.endsWith(".ipa") || n.endsWith(".epub") || n.endsWith(".cbz") ||
                    n.endsWith(".xpi") -> ZIP
                n.endsWith(".7z") -> SEVEN_ZIP
                n.endsWith(".rar") || n.endsWith(".r00") || n.endsWith(".cbr") -> RAR
                n.endsWith(".gz") -> GZIP
                n.endsWith(".bz2") -> BZIP2
                n.endsWith(".xz") -> XZ
                n.endsWith(".zst") -> ZSTD
                n.endsWith(".lz4") -> LZ4
                else -> null
            }
        }

        private val KNOWN_EXTENSIONS = listOf(
            ".tar.gz", ".tar.bz2", ".tar.xz", ".tar.zst", ".tar.lz4",
            ".tgz", ".tbz2", ".tbz", ".txz", ".tzst",
            ".zip", ".7z", ".tar", ".rar", ".cbr", ".gz", ".bz2", ".xz", ".zst", ".lz4"
        )

        /** Strips known archive extensions (including compound ones like `.tar.gz`). */
        fun stripExtension(name: String): String {
            var current = name
            while (true) {
                val lower = current.lowercase()
                val match = KNOWN_EXTENSIONS.firstOrNull { lower.endsWith(it) } ?: break
                val stripped = current.dropLast(match.length)
                if (stripped.isEmpty()) break
                current = stripped
            }
            return current
        }

        /** Name used when the user has not typed an extension yet. */
        fun suggestedName(format: ArchiveFormat, base: String): String =
            if (base.lowercase().endsWith(".${format.extension}")) base else "$base.${format.extension}"

        /** Fallback magic-byte detection when an incoming content:// URI has no extension. */
        fun detectByMagic(file: java.io.File): ArchiveFormat? = runCatching {
            val buf = ByteArray(265)
            val n = file.inputStream().use { it.read(buf) }
            when {
                n >= 4 && buf[0] == 0x50.toByte() && buf[1] == 0x4B.toByte() &&
                    (buf[2] == 0x03.toByte() || buf[2] == 0x05.toByte() || buf[2] == 0x07.toByte()) -> ZIP
                n >= 6 && buf[0] == 0x37.toByte() && buf[1] == 0x7A.toByte() &&
                    buf[2] == 0xBC.toByte() && buf[3] == 0xAF.toByte() &&
                    buf[4] == 0x27.toByte() && buf[5] == 0x1C.toByte() -> SEVEN_ZIP
                n >= 4 && buf[0] == 0x52.toByte() && buf[1] == 0x61.toByte() &&
                    buf[2] == 0x72.toByte() && buf[3] == 0x21.toByte() -> RAR
                n >= 2 && buf[0] == 0x1F.toByte() && buf[1] == 0x8B.toByte() -> GZIP
                n >= 6 && buf[0] == 0xFD.toByte() && buf[1] == 0x37.toByte() &&
                    buf[2] == 0x7A.toByte() && buf[3] == 0x58.toByte() -> XZ
                n >= 3 && buf[0] == 0x42.toByte() && buf[1] == 0x5A.toByte() &&
                    buf[2] == 0x68.toByte() -> BZIP2
                n >= 4 && buf[0] == 0x28.toByte() && buf[1] == 0xB5.toByte() &&
                    buf[2] == 0x2F.toByte() && buf[3] == 0xFD.toByte() -> ZSTD
                n >= 4 && buf[0] == 0x04.toByte() && buf[1] == 0x22.toByte() &&
                    buf[2] == 0x4D.toByte() && buf[3] == 0x18.toByte() -> LZ4
                n >= 262 && buf[257] == 'u'.code.toByte() && buf[258] == 's'.code.toByte() &&
                    buf[259] == 't'.code.toByte() && buf[260] == 'a'.code.toByte() &&
                    buf[261] == 'r'.code.toByte() -> TAR
                else -> null
            }
        }.getOrNull()
    }
}
