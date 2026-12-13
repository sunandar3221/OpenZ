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

    /** Only ZIP creation can encrypt; 7Z and the TAR family are written unencrypted. */
    val encryptable: Boolean
        get() = this == ZIP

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

        /** Name used when the user has not typed an extension yet. */
        fun suggestedName(format: ArchiveFormat, base: String): String =
            if (base.lowercase().endsWith(".${format.extension}")) base else "$base.${format.extension}"
    }
}
