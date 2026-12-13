package org.openz.core.model

import androidx.compose.runtime.Immutable
import org.openz.core.archive.ArchiveFormat
import java.io.File

enum class EntryKind {
    FOLDER, ARCHIVE, IMAGE, VIDEO, AUDIO, TEXT, FILE;

    companion object {
        private val IMAGES = setOf("jpg", "jpeg", "png", "gif", "webp", "bmp", "heic", "heif", "avif", "svg")
        private val VIDEOS = setOf("mp4", "mkv", "webm", "avi", "mov", "3gp", "m4v", "ts", "flv")
        private val AUDIOS = setOf("mp3", "flac", "ogg", "opus", "wav", "m4a", "aac", "amr", "mid")
        private val TEXTS = setOf(
            "txt", "log", "md", "markdown", "json", "xml", "yml", "yaml", "ini", "conf", "properties",
            "csv", "tsv", "html", "htm", "css", "js", "kt", "kts", "java", "c", "h", "cpp", "py",
            "sh", "bat", "gradle", "pro", "srt", "vtt", "sql", "toml"
        )

        fun of(name: String, isDirectory: Boolean): EntryKind {
            if (isDirectory) return FOLDER
            if (ArchiveFormat.detect(name) != null) return ARCHIVE
            val ext = name.substringAfterLast('.', "").lowercase()
            return when {
                ext in IMAGES -> IMAGE
                ext in VIDEOS -> VIDEO
                ext in AUDIOS -> AUDIO
                ext in TEXTS -> TEXT
                else -> FILE
            }
        }
    }
}

/** One row in the file browser or in an archive listing. */
@Immutable
data class FsEntry(
    val name: String,
    val path: String,
    val isDirectory: Boolean,
    val size: Long,
    val modified: Long,
    val kind: EntryKind,
    val childCount: Int = -1,
    val format: ArchiveFormat? = null,
    /** Only set for entries inside an archive. */
    val packedSize: Long = -1L,
    val encrypted: Boolean = false
) {
    fun toFile(): File = File(path)
}

/** Flattened entry of an opened archive. */
@Immutable
data class ArchiveNode(
    val name: String,
    val fullName: String,
    val isDirectory: Boolean,
    val size: Long,
    val packedSize: Long,
    val encrypted: Boolean,
    val modified: Long
)
