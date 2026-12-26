package org.openz.core.archive

import org.openz.core.model.ArchiveNode
import java.io.ByteArrayInputStream
import java.io.DataInputStream

internal interface NativeProgressCallback {
    fun onProgress(detail: String, current: Int, total: Int)
    fun isCancelled(): Boolean
    fun onConflict(name: String, isDir: Boolean): Int = 0
}

internal object RustArchiveEngine {

    init {
        System.loadLibrary("openz_engine")
    }

    external fun isRar5(path: String): Boolean

    external fun isEncrypted(path: String, format: String): Boolean

    external fun list(
        path: String,
        format: String,
        password: String?,
        callback: NativeProgressCallback?
    ): ByteArray

    external fun extract(
        path: String,
        format: String,
        password: String?,
        destDir: String,
        callback: NativeProgressCallback?
    ): ByteArray

    external fun extractEntry(
        path: String,
        format: String,
        password: String?,
        entryName: String,
        destPath: String
    ): Boolean

    external fun extractSelected(
        path: String,
        format: String,
        password: String?,
        innerBase: String,
        selectedPaths: Array<String>,
        selectedDirs: BooleanArray,
        destDir: String,
        callback: NativeProgressCallback?
    ): ByteArray

    external fun create(
        sourcePaths: Array<String>,
        sourceNames: Array<String>,
        destPath: String,
        format: String,
        password: String?,
        level: Int,
        callback: NativeProgressCallback?
    )

    external fun updateZipEntry(
        archivePath: String,
        entryPath: String,
        replacementPath: String,
        password: String?
    )

    external fun deleteZipEntries(
        archivePath: String,
        entryPaths: Array<String>
    )

    external fun addFileToZip(
        archivePath: String,
        sourcePath: String,
        entryPath: String,
        password: String?,
        level: Int
    )

    fun decodeNodes(bytes: ByteArray): List<ArchiveNode> {
        if (bytes.isEmpty()) return emptyList()
        DataInputStream(ByteArrayInputStream(bytes)).use { input ->
            val count = input.readInt()
            val out = ArrayList<ArchiveNode>(count.coerceAtLeast(0))
            for (i in 0 until count) {
                val name = readUtf8(input)
                val fullName = readUtf8(input)
                val isDirectory = input.readByte().toInt() != 0
                val size = input.readLong()
                val packedSize = input.readLong()
                val encrypted = input.readByte().toInt() != 0
                val modified = input.readLong()
                out += ArchiveNode(
                    name = name,
                    fullName = fullName,
                    isDirectory = isDirectory,
                    size = size,
                    packedSize = packedSize,
                    encrypted = encrypted,
                    modified = modified
                )
            }
            return out
        }
    }

    fun decodeStrings(bytes: ByteArray): List<String> {
        if (bytes.isEmpty()) return emptyList()
        DataInputStream(ByteArrayInputStream(bytes)).use { input ->
            val count = input.readInt()
            val out = ArrayList<String>(count.coerceAtLeast(0))
            for (i in 0 until count) {
                out += readUtf8(input)
            }
            return out
        }
    }

    private fun readUtf8(input: DataInputStream): String {
        val len = input.readInt()
        if (len <= 0) return ""
        val data = ByteArray(len)
        input.readFully(data)
        return String(data, Charsets.UTF_8)
    }
}
