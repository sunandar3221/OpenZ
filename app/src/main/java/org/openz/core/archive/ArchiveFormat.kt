package org.openz.core.archive

/**
 * Archive formats OpenZ can read and/or write.
 *
 * Read support comes from three engines:
 *  - ZIP family  -> zip4j (AES, split volumes)
 *  - TAR family  -> Apache Commons Compress (+ XZ for Java)
 *  - 7Z / RAR4   -> Commons Compress (read/write 7Z) / junrar (read RAR4)
 *  - RAR5        -> libarchive through `me.zhanghai.android.libarchive` (read only)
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
    GZIP("GZ", "gz", true),
    BZIP2("BZ2", "bz2", true),
    XZ("XZ", "xz", true),
    RAR("RAR", "rar", false);

    val isTar: Boolean
        get() = this == TAR || this == TAR_GZ || this == TAR_BZ2 || this == TAR_XZ

    /** Single-file compressors (no container, no entry names). */
    val isSingleStream: Boolean
        get() = this == GZIP || this == BZIP2 || this == XZ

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
                n.endsWith(".tar") -> TAR
                n.endsWith(".zip") || n.endsWith(".jar") || n.endsWith(".apk") ||
                    n.endsWith(".xapk") || n.endsWith(".apks") || n.endsWith(".apkm") ||
                    n.endsWith(".epub") || n.endsWith(".cbz") || n.endsWith(".xpi") -> ZIP
                n.endsWith(".7z") -> SEVEN_ZIP
                n.endsWith(".rar") || n.endsWith(".r00") -> RAR
                n.endsWith(".gz") -> GZIP
                n.endsWith(".bz2") -> BZIP2
                n.endsWith(".xz") -> XZ
                else -> null
            }
        }

        private val KNOWN_EXTENSIONS = listOf(
            ".tar.gz", ".tar.bz2", ".tar.xz",
            ".tgz", ".tbz2", ".tbz", ".txz",
            ".zip", ".7z", ".tar", ".rar", ".gz", ".bz2", ".xz"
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
            val buf = ByteArray(8)
            val n = file.inputStream().use { it.read(buf) }
            when {
                n >= 4 && buf[0] == 0x50.toByte() && buf[1] == 0x4B.toByte() &&
                    (buf[2] == 0x03.toByte() || buf[2] == 0x05.toByte()) -> ZIP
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
                else -> null
            }
        }.getOrNull()
    }
}
