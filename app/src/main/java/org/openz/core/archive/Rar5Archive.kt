package org.openz.core.archive

import android.os.ParcelFileDescriptor
import me.zhanghai.android.libarchive.Archive
import me.zhanghai.android.libarchive.ArchiveEntry
import org.openz.core.fs.Reporter
import org.openz.core.fs.WriteAccess
import org.openz.core.model.ArchiveNode
import java.io.File
import java.io.OutputStream
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicBoolean

/**
 * RAR5 reader backed by libarchive.
 *
 * Junrar only understands RAR4 and throws `UnsupportedRarV5Exception` for RAR5, so these archives
 * are listed and extracted through the native libarchive build bundled by
 * `me.zhanghai.android.libarchive`. Reading is the whole scope: RAR creation stays unsupported,
 * and libarchive cannot decrypt RAR entries.
 */
internal object Rar5Archive {

    /** "Rar!\u001A\u0007\u0001\u0000" — RAR4 ends in 0x00 0x00, RAR5 in 0x01 0x00. */
    private val MAGIC = byteArrayOf(0x52, 0x61, 0x72, 0x21, 0x1A, 0x07, 0x01, 0x00)

    private const val BLOCK_SIZE = 64L * 1024
    private const val BUFFER_SIZE = 128 * 1024

    fun isRar5(file: File): Boolean {
        val head = ByteArray(MAGIC.size)
        val read = runCatching { file.inputStream().use { it.read(head) } }.getOrDefault(-1)
        return read == MAGIC.size && head.contentEquals(MAGIC)
    }

    fun list(file: File): List<ArchiveNode> {
        val nodes = ArrayList<ArchiveNode>()
        open(file).use { session ->
            while (true) {
                val entry = Archive.readNextHeader(session.handle)
                if (entry == 0L) break
                val name = nameOf(entry)?.replace('\\', '/') ?: continue
                val stat = ArchiveEntry.stat(entry)
                val directory = isDirectory(stat.stMode)
                nodes += ArchiveNode(
                    name = name.trimEnd('/').substringAfterLast('/'),
                    fullName = name,
                    isDirectory = directory,
                    size = if (directory) 0L else stat.stSize,
                    packedSize = -1L,
                    encrypted = ArchiveEntry.isEncrypted(entry),
                    modified = stat.stMtim.tvSec * 1000
                )
            }
        }
        return nodes
    }

    fun extract(
        file: File,
        destDir: File,
        report: Reporter,
        cancelled: AtomicBoolean
    ): List<String> {
        val errors = ArrayList<String>()
        open(file).use { session ->
            var done = 0
            while (true) {
                if (cancelled.get()) break
                val entry = Archive.readNextHeader(session.handle)
                if (entry == 0L) break
                val name = nameOf(entry)?.replace('\\', '/') ?: continue
                done++
                report(name, done, done)
                val stat = ArchiveEntry.stat(entry)
                val target = try {
                    ArchiveService.safeResolve(destDir, name)
                } catch (e: Exception) {
                    errors += "$name: ${e.message}"
                    continue
                }
                if (isDirectory(stat.stMode)) {
                    if (!WriteAccess.mkdirs(target)) errors += "$name: cannot create folder"
                    continue
                }
                if (ArchiveEntry.isEncrypted(entry)) {
                    errors += "$name: encrypted entry — extract this archive with another app"
                    continue
                }
                try {
                    WriteAccess.open(target).use { out -> copyEntry(session.handle, out) }
                    WriteAccess.touch(target, stat.stMtim.tvSec * 1000)
                } catch (e: Exception) {
                    errors += "$name: ${e.message ?: "cannot read entry"}"
                }
            }
        }
        return errors
    }

    fun extractEntry(file: File, entryName: String, dest: File): Boolean {
        val wanted = entryName.replace('\\', '/').trimStart('/')
        open(file).use { session ->
            while (true) {
                val entry = Archive.readNextHeader(session.handle)
                if (entry == 0L) return false
                val name = nameOf(entry)?.replace('\\', '/')?.trimStart('/') ?: continue
                if (name != wanted) continue
                val stat = ArchiveEntry.stat(entry)
                if (isDirectory(stat.stMode)) {
                    WriteAccess.mkdirs(dest)
                    return true
                }
                if (ArchiveEntry.isEncrypted(entry)) {
                    throw UnsupportedEncryptionException(
                        "This RAR5 entry is encrypted — extract it with another app"
                    )
                }
                WriteAccess.open(dest).use { out -> copyEntry(session.handle, out) }
                return true
            }
        }
    }

    // ------------------------------------------------------------------ internals

    private class Session(val handle: Long, private val file: ParcelFileDescriptor) : AutoCloseable {
        override fun close() {
            runCatching { Archive.readFree(handle) }
            runCatching { file.close() }
        }
    }

    private fun open(file: File): Session {
        val handle = Archive.readNew()
        var fd: ParcelFileDescriptor? = null
        try {
            Archive.setCharset(handle, Charsets.UTF_8.name().toByteArray(Charsets.UTF_8))
            Archive.readSupportFilterAll(handle)
            Archive.readSupportFormatAll(handle)
            fd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
            val descriptor = fd ?: throw IllegalStateException("No descriptor for ${file.name}")
            Archive.readOpenFd(handle, descriptor.fd, BLOCK_SIZE)
            if (Archive.readHasEncryptedEntries(handle) == 1) {
                throw UnsupportedEncryptionException(
                    "This RAR5 archive is encrypted — extract it with another app"
                )
            }
            return Session(handle, descriptor)
        } catch (t: Throwable) {
            runCatching { fd?.close() }
            runCatching { Archive.readFree(handle) }
            throw t
        }
    }

    private fun copyEntry(handle: Long, out: OutputStream) {
        val buffer = ByteBuffer.allocate(BUFFER_SIZE)
        while (true) {
            buffer.clear()
            Archive.readData(handle, buffer)
            buffer.flip()
            if (!buffer.hasRemaining()) return
            val chunk = ByteArray(buffer.remaining())
            buffer.get(chunk)
            out.write(chunk)
        }
    }

    private fun nameOf(entry: Long): String? {
        ArchiveEntry.pathnameUtf8(entry)?.takeIf { it.isNotEmpty() }?.let { return it }
        return ArchiveEntry.pathname(entry)?.toString(Charsets.UTF_8)?.takeIf { it.isNotEmpty() }
    }

    private fun isDirectory(mode: Int): Boolean = (mode and ArchiveEntry.AE_IFMT) == ArchiveEntry.AE_IFDIR
}
