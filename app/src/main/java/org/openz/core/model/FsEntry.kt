package org.openz.core.model

import org.openz.core.archive.ArchiveFormat
import java.io.File

enum class EntryKind { FOLDER, ARCHIVE, FILE }

/** One row in the file browser or in an archive listing. */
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
data class ArchiveNode(
    val name: String,
    val fullName: String,
    val isDirectory: Boolean,
    val size: Long,
    val packedSize: Long,
    val encrypted: Boolean,
    val modified: Long
)
