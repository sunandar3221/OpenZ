package org.openz.core.archive

import net.lingala.zip4j.model.FileHeader
import net.lingala.zip4j.model.ZipParameters
import net.lingala.zip4j.model.enums.AesKeyStrength
import net.lingala.zip4j.model.enums.CompressionLevel
import net.lingala.zip4j.model.enums.CompressionMethod
import net.lingala.zip4j.model.enums.EncryptionMethod
import net.lingala.zip4j.ZipFile
import org.apache.commons.compress.archivers.sevenz.SevenZArchiveEntry
import org.apache.commons.compress.archivers.sevenz.SevenZFile
import org.apache.commons.compress.archivers.sevenz.SevenZMethod
import org.apache.commons.compress.archivers.sevenz.SevenZMethodConfiguration
import org.apache.commons.compress.archivers.sevenz.SevenZOutputFile
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorOutputStream
import org.apache.commons.compress.compressors.gzip.GzipCompressorInputStream
import org.apache.commons.compress.compressors.gzip.GzipCompressorOutputStream
import org.apache.commons.compress.compressors.xz.XZCompressorInputStream
import org.apache.commons.compress.compressors.xz.XZCompressorOutputStream
import com.github.junrar.Archive
import org.openz.core.fs.FileOps
import org.openz.core.fs.ReadAccess
import org.openz.core.fs.Reporter
import org.openz.core.fs.WriteAccess
import org.openz.core.model.ArchiveNode
import org.tukaani.xz.LZMA2Options
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FilterInputStream
import java.io.FilterOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.atomic.AtomicBoolean
import java.util.Date

class PasswordRequiredException : Exception("Password required")
class WrongPasswordException : Exception("Wrong password")
class UnsupportedFormatException(format: ArchiveFormat) :
    Exception("${format.label} creation is not supported by OpenZ yet")
class UnsupportedEncryptionException(message: String) : Exception(message)

/**
 * Archive read/write engine.
 *
 * All entry paths are validated before they touch the file system, so a crafted
 * archive cannot write outside the chosen destination (zip-slip).
 */
object ArchiveService {

    fun open(
        file: File,
        format: ArchiveFormat,
        password: String?,
        report: Reporter,
        cancelled: AtomicBoolean
    ): List<ArchiveNode> = when (format) {
        ArchiveFormat.ZIP -> openZip(file, password)
        ArchiveFormat.RAR -> if (Rar5Archive.isRar5(file)) {
            Rar5Archive.list(file)
        } else {
            openRar(file, password)
        }
        ArchiveFormat.SEVEN_ZIP -> openSevenZip(file, password, report, cancelled)
        else -> openTarFamily(file, format, report, cancelled)
    }

    fun extract(
        file: File,
        format: ArchiveFormat,
        password: String?,
        destDir: File,
        report: Reporter,
        cancelled: AtomicBoolean
    ): List<String> {
        WriteAccess.mkdirs(destDir)
        return when (format) {
            ArchiveFormat.ZIP -> extractZip(file, password, destDir, report, cancelled)
            ArchiveFormat.RAR -> if (Rar5Archive.isRar5(file)) {
                Rar5Archive.extract(file, destDir, report, cancelled)
            } else {
                extractRar(file, password, destDir, report, cancelled)
            }
            ArchiveFormat.SEVEN_ZIP -> extractSevenZip(file, password, destDir, report, cancelled)
            else -> extractTarFamily(file, format, destDir, report, cancelled)
        }
    }

    fun create(
        sources: List<File>,
        dest: File,
        format: ArchiveFormat,
        password: String?,
        level: Int,
        report: Reporter,
        cancelled: AtomicBoolean,
        scratchDir: File? = null
    ) {
        if (sources.isEmpty()) error("Nothing to compress")
        // A protected destination (`Android/data`) cannot be opened by the app process, so the
        // archive is built in the cache first and copied over with the shell afterwards.
        val direct = canWriteDirectly(dest)
        val target = if (direct || scratchDir == null) dest else File(scratchDir, dest.name)
        if (target != dest) {
            scratchDir?.let { WriteAccess.mkdirs(it) }
            target.delete()
        }
        try {
            when (format) {
                ArchiveFormat.ZIP -> createZip(sources, target, password, level, report, cancelled)
                ArchiveFormat.SEVEN_ZIP -> createSevenZip(sources, target, password, level, report, cancelled)
                ArchiveFormat.TAR, ArchiveFormat.TAR_GZ, ArchiveFormat.TAR_BZ2, ArchiveFormat.TAR_XZ ->
                    createTar(sources, target, format, report, cancelled)
                ArchiveFormat.GZIP, ArchiveFormat.BZIP2, ArchiveFormat.XZ ->
                    createSingleStream(sources, target, format, report, cancelled)
                else -> throw UnsupportedFormatException(format)
            }
            if (cancelled.get()) {
                target.delete()
                return
            }
            if (target != dest) {
                val copied = WriteAccess.copyOver(target, dest)
                target.delete()
                if (!copied) error("Cannot write ${dest.absolutePath} — grant Shizuku access")
            }
        } catch (t: Throwable) {
            target.delete()
            throw t
        }
    }

    /** Probes the destination without leaving a half-written archive behind. */
    private fun canWriteDirectly(dest: File): Boolean {
        dest.parentFile?.let { WriteAccess.mkdirs(it) }
        return runCatching {
            dest.outputStream().close()
            dest.delete()
            true
        }.getOrDefault(false)
    }

    // ---------------------------------------------------------------- ZIP family

    private fun zipFile(file: File, password: String?): ZipFile {
        val zip = ZipFile(file)
        if (!password.isNullOrEmpty()) zip.setPassword(password.toCharArray())
        return zip
    }

    private val encryptedCache = java.util.concurrent.ConcurrentHashMap<String, Boolean>()

    fun shouldProbeEncryption(fileName: String): Boolean {
        val n = fileName.lowercase()
        return n.endsWith(".zip") || n.endsWith(".7z") || n.endsWith(".rar") || n.endsWith(".r00")
    }

    fun isEncryptedCached(file: File, format: ArchiveFormat?): Boolean? {
        if (format != ArchiveFormat.ZIP && format != ArchiveFormat.SEVEN_ZIP && format != ArchiveFormat.RAR) return false
        if (!shouldProbeEncryption(file.name)) return false
        val key = "${file.absolutePath}|${file.lastModified()}|${file.length()}"
        return encryptedCache[key]
    }

    fun isEncrypted(file: File, format: ArchiveFormat): Boolean {
        if (!file.isFile || !file.canRead() || file.length() < 4L) return false
        if (format != ArchiveFormat.ZIP && format != ArchiveFormat.SEVEN_ZIP && format != ArchiveFormat.RAR) return false
        if (!shouldProbeEncryption(file.name)) return false
        val key = "${file.absolutePath}|${file.lastModified()}|${file.length()}"
        encryptedCache[key]?.let { return it }
        if (encryptedCache.size > 2000) encryptedCache.clear()
        val result = runCatching {
            when (format) {
                ArchiveFormat.ZIP -> {
                    try {
                        val zip = ZipFile(file)
                        zip.isEncrypted || zip.fileHeaders.any { it.isEncrypted }
                    } catch (e: Exception) {
                        isPasswordError(e)
                    }
                }
                ArchiveFormat.SEVEN_ZIP -> {
                    try {
                        SevenZFile(file).use { zf ->
                            var encrypted = false
                            var entry = zf.nextEntry
                            while (entry != null) {
                                if (entry.contentMethods?.any { it.method == SevenZMethod.AES256SHA256 } == true) {
                                    encrypted = true
                                    break
                                }
                                if (!entry.isDirectory && entry.size > 0) {
                                    zf.read()
                                    break
                                }
                                entry = zf.nextEntry
                            }
                            encrypted
                        }
                    } catch (e: Exception) {
                        isPasswordError(e)
                    }
                }
                ArchiveFormat.RAR -> {
                    if (Rar5Archive.isRar5(file)) {
                        try {
                            Rar5Archive.list(file).any { it.encrypted }
                        } catch (e: Exception) {
                            isPasswordError(e)
                        }
                    } else {
                        try {
                            Archive(file).use { it.isEncrypted || it.fileHeaders?.any { h -> h.isEncrypted } == true }
                        } catch (e: Exception) {
                            isPasswordError(e)
                        }
                    }
                }
                else -> false
            }
        }.getOrDefault(false)
        encryptedCache[key] = result
        return result
    }

    private fun openZip(file: File, password: String?): List<ArchiveNode> {
        val zip = zipFile(file, password)
        val headers: List<FileHeader> = try {
            zip.fileHeaders
        } catch (e: Exception) {
            throw mapZipError(e, password)
        }
        return headers.map { h ->
            ArchiveNode(
                name = h.fileName.trimEnd('/').substringAfterLast('/'),
                fullName = h.fileName,
                isDirectory = h.isDirectory,
                size = h.uncompressedSize,
                packedSize = h.compressedSize,
                encrypted = h.isEncrypted,
                modified = h.lastModifiedTime
            )
        }
    }

    private fun extractZip(
        file: File,
        password: String?,
        destDir: File,
        report: Reporter,
        cancelled: AtomicBoolean
    ): List<String> {
        val zip = zipFile(file, password)
        if (zip.isEncrypted && password.isNullOrEmpty()) throw PasswordRequiredException()
        val headers = try {
            zip.fileHeaders
        } catch (e: Exception) {
            throw mapZipError(e, password)
        }
        val totalBytes = headers.sumOf { it.uncompressedSize.coerceAtLeast(0L) }.coerceAtLeast(1L)
        var doneBytes = 0L
        val errors = ArrayList<String>()
        for (h in headers) {
            if (cancelled.get()) break
            report(h.fileName, (doneBytes * 100 / totalBytes).toInt().coerceIn(0, 100), 100)
            val target = try {
                safeResolve(destDir, h.fileName)
            } catch (e: Exception) {
                errors += "${h.fileName}: ${e.message}"
                continue
            }
            try {
                if (h.isDirectory) {
                    WriteAccess.mkdirs(target)
                } else {
                    zip.getInputStream(h).use { input ->
                        BufferedOutputStream(WriteAccess.open(target), FileOps.DEFAULT_BUFFER).use { out ->
                            copyWithProgress(input, out, h.fileName, doneBytes, totalBytes, report) { added ->
                                doneBytes += added
                            }
                        }
                    }
                    WriteAccess.touch(target, h.lastModifiedTime)
                }
            } catch (e: Exception) {
                if (isPasswordError(e) || (!password.isNullOrEmpty() && (h.isEncrypted || isCorruptOrDecompressError(e)))) {
                    target.delete()
                    throw if (password.isNullOrEmpty()) PasswordRequiredException() else WrongPasswordException()
                }
                errors += "${h.fileName}: ${e.message}"
            }
        }
        return errors
    }

    private fun createZip(
        sources: List<File>,
        dest: File,
        password: String?,
        level: Int,
        report: Reporter,
        cancelled: AtomicBoolean
    ) {
        val zip = zipFile(dest, password)
        zip.setCharset(Charsets.UTF_8)
        val params = ZipParameters().apply {
            compressionMethod = if (level <= 0) CompressionMethod.STORE else CompressionMethod.DEFLATE
            compressionLevel = when {
                level <= 0 -> CompressionLevel.NO_COMPRESSION
                level <= 3 -> CompressionLevel.FASTEST
                level <= 6 -> CompressionLevel.NORMAL
                level <= 8 -> CompressionLevel.HIGHER
                else -> CompressionLevel.MAXIMUM
            }
            if (!password.isNullOrEmpty()) {
                isEncryptFiles = true
                encryptionMethod = EncryptionMethod.AES
                aesKeyStrength = AesKeyStrength.KEY_STRENGTH_256
            }
        }
        val files = ArrayList<CollectedFile>()
        for (src in sources) collectForTar(src, src.name, files, excludePath = dest.absolutePath)
        if (files.isEmpty()) error("Nothing to compress — select at least one file or folder")
        val totalBytes = files.sumOf { if (it.isDirectory) 0L else it.size.coerceAtLeast(0L) }.coerceAtLeast(1L)
        var doneBytes = 0L
        var lastPercent = -1
        fun emitProgress(name: String) {
            val pct = (doneBytes * 100 / totalBytes).toInt().coerceIn(0, 100)
            if (pct != lastPercent) {
                lastPercent = pct
                report(name, pct, 100)
            }
        }
        for (item in files) {
            if (cancelled.get()) break
            emitProgress(item.name)
            if (item.isDirectory) {
                val hasChildren = files.any { it !== item && it.name.startsWith("${item.name}/") }
                if (!hasChildren) {
                    val dirParams = ZipParameters(params).apply {
                        fileNameInZip = "${item.name}/"
                        compressionMethod = CompressionMethod.STORE
                        isEncryptFiles = false
                    }
                    zip.addStream(ByteArrayInputStream(ByteArray(0)), dirParams)
                }
            } else {
                val entryParams = ZipParameters(params).apply {
                    fileNameInZip = item.name
                    if (item.modified > 0) lastModifiedFileTime = item.modified
                }
                BufferedInputStream(ReadAccess.open(item.file), FileOps.DEFAULT_BUFFER).use { raw ->
                    val counted = CountingInputStream(raw) { n ->
                        doneBytes += n
                        emitProgress(item.name)
                    }
                    zip.addStream(counted, entryParams)
                }
            }
        }
    }

    fun updateZipEntry(archiveFile: File, entryPath: String, replacement: File, password: String?) {
        val zip = zipFile(archiveFile, password)
        zip.setCharset(Charsets.UTF_8)
        val params = ZipParameters().apply {
            fileNameInZip = entryPath.replace('\\', '/').trimStart('/')
            isOverrideExistingFilesInZip = true
            compressionMethod = CompressionMethod.DEFLATE
            compressionLevel = CompressionLevel.NORMAL
            if (!password.isNullOrEmpty()) {
                isEncryptFiles = true
                encryptionMethod = EncryptionMethod.AES
                aesKeyStrength = AesKeyStrength.KEY_STRENGTH_256
            }
        }
        BufferedInputStream(replacement.inputStream(), FileOps.DEFAULT_BUFFER).use { input ->
            zip.addStream(input, params)
        }
    }

    fun deleteZipEntries(archiveFile: File, entryPaths: List<String>, password: String?) {
        val zip = zipFile(archiveFile, password)
        for (path in entryPaths) {
            zip.removeFile(path.replace('\\', '/').trimStart('/'))
        }
    }

    fun addFileToZip(archiveFile: File, source: File, entryPath: String, password: String?, level: Int) {
        val zip = zipFile(archiveFile, password)
        zip.setCharset(Charsets.UTF_8)
        val params = ZipParameters().apply {
            fileNameInZip = entryPath.replace('\\', '/').trimStart('/')
            isOverrideExistingFilesInZip = true
            compressionMethod = if (level <= 0) CompressionMethod.STORE else CompressionMethod.DEFLATE
            compressionLevel = when {
                level <= 0 -> CompressionLevel.NO_COMPRESSION
                level <= 3 -> CompressionLevel.FASTEST
                level <= 6 -> CompressionLevel.NORMAL
                level <= 8 -> CompressionLevel.HIGHER
                else -> CompressionLevel.MAXIMUM
            }
            if (!password.isNullOrEmpty()) {
                isEncryptFiles = true
                encryptionMethod = EncryptionMethod.AES
                aesKeyStrength = AesKeyStrength.KEY_STRENGTH_256
            }
        }
        BufferedInputStream(ReadAccess.open(source), FileOps.DEFAULT_BUFFER).use { input ->
            zip.addStream(input, params)
        }
    }

    private fun mapZipError(e: Exception, password: String?, entryEncrypted: Boolean = false): Exception = when {
        isPasswordError(e) && password.isNullOrEmpty() -> PasswordRequiredException()
        isPasswordError(e) -> WrongPasswordException()
        !password.isNullOrEmpty() && (entryEncrypted || isCorruptOrDecompressError(e)) -> WrongPasswordException()
        else -> e
    }

    private fun isCorruptOrDecompressError(e: Throwable): Boolean {
        var cur: Throwable? = e
        while (cur != null) {
            val cls = cur.javaClass.simpleName.lowercase()
            if (cls.contains("corrupt") || cls.contains("dataformat") || cls.contains("eof") ||
                cls.contains("crc") || cls.contains("xz") || cls.contains("lzma")
            ) {
                return true
            }
            val text = (cur.message ?: "").lowercase()
            if (text.contains("compress") || text.contains("corrupt") || text.contains("crc") ||
                text.contains("checksum") || text.contains("lzma") || text.contains("inflate") ||
                text.contains("deflate") || text.contains("invalid") || text.contains("unexpected") ||
                text.contains("header") || text.contains("bad") || text.contains("eof")
            ) {
                return true
            }
            cur = cur.cause
        }
        return false
    }

    private fun isPasswordError(e: Throwable): Boolean {
        var cur: Throwable? = e
        while (cur != null) {
            if (cur is org.apache.commons.compress.PasswordRequiredException || isWrongPassword(cur)) return true
            val cls = cur.javaClass.simpleName.lowercase()
            if (cls.contains("password") || cls.contains("encrypt")) return true
            cur = cur.cause
        }
        return false
    }

    private fun isWrongPassword(e: Throwable): Boolean {
        val text = (e.message ?: "").lowercase()
        return text.contains("password") || text.contains("encrypt") ||
            text.contains("wrong") || text.contains("mac")
    }

    // ---------------------------------------------------------------- 7-Zip

    private fun createSevenZip(
        sources: List<File>,
        dest: File,
        password: String?,
        level: Int,
        report: Reporter,
        cancelled: AtomicBoolean
    ) {
        val files = ArrayList<CollectedFile>()
        for (src in sources) collectForTar(src, src.name, files, excludePath = dest.absolutePath)
        if (files.isEmpty()) error("Nothing to compress — select at least one file or folder")
        val options = LZMA2Options(level.coerceIn(0, 9))
        val totalBytes = files.sumOf { if (it.isDirectory) 0L else it.size.coerceAtLeast(0L) }.coerceAtLeast(1L)
        var doneBytes = 0L
        var lastPercent = -1
        fun emitProgress(name: String) {
            val pct = (doneBytes * 100 / totalBytes).toInt().coerceIn(0, 100)
            if (pct != lastPercent) {
                lastPercent = pct
                report(name, pct, 100)
            }
        }
        val sevenZOut = if (password.isNullOrEmpty()) {
            SevenZOutputFile(dest)
        } else {
            SevenZOutputFile(dest, password.toCharArray())
        }
        sevenZOut.use { out ->
            if (password.isNullOrEmpty()) {
                out.setContentMethods(listOf(SevenZMethodConfiguration(SevenZMethod.LZMA2, options)))
            }
            for (item in files) {
                if (cancelled.get()) break
                emitProgress(item.name)
                val directory = item.isDirectory
                val entry = SevenZArchiveEntry()
                entry.setName(if (directory && !item.name.endsWith("/")) "${item.name}/" else item.name)
                entry.setDirectory(directory)
                if (!directory) entry.setSize(item.size)
                if (item.modified > 0) {
                    entry.setLastModifiedDate(Date(item.modified))
                    entry.setHasLastModifiedDate(true)
                }
                out.putArchiveEntry(entry)
                if (!directory) {
                    BufferedInputStream(ReadAccess.open(item.file), FileOps.DEFAULT_BUFFER).use { input ->
                        copyInto(input, out) { n ->
                            doneBytes += n
                            emitProgress(item.name)
                        }
                    }
                }
                out.closeArchiveEntry()
            }
        }
        WriteAccess.touch(dest, System.currentTimeMillis())
    }

    /** `SevenZOutputFile` is not an `OutputStream`, so `copyTo` does not apply. */
    private fun copyInto(input: InputStream, out: SevenZOutputFile, onBytes: (Int) -> Unit = {}) {
        val buffer = ByteArray(FileOps.DEFAULT_BUFFER)
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            out.write(buffer, 0, read)
            onBytes(read)
        }
    }

    private fun openSevenZip(
        file: File,
        password: String?,
        report: Reporter,
        cancelled: AtomicBoolean
    ): List<ArchiveNode> {
        val out = ArrayList<ArchiveNode>()
        sevenZip(file, password).use { zf ->
            var entry = zf.nextEntry
            var index = 0
            while (entry != null) {
                if (cancelled.get()) break
                index++
                report(entry.name, index, 0)
                out += ArchiveNode(
                    name = entry.name.trimEnd('/').substringAfterLast('/'),
                    fullName = entry.name,
                    isDirectory = entry.isDirectory,
                    size = entry.size,
                    packedSize = -1L,
                    encrypted = entry.contentMethods?.any { it.method == SevenZMethod.AES256SHA256 } == true ||
                        !password.isNullOrEmpty(),
                    modified = entry.lastModifiedDate?.time ?: 0L
                )
                entry = zf.nextEntry
            }
        }
        return out
    }

    private fun extractSevenZip(
        file: File,
        password: String?,
        destDir: File,
        report: Reporter,
        cancelled: AtomicBoolean
    ): List<String> {
        val errors = ArrayList<String>()
        sevenZip(file, password).use { zf ->
            val totalBytes = zf.entries.sumOf { it.size.coerceAtLeast(0L) }.coerceAtLeast(1L)
            var doneBytes = 0L
            var entry = zf.nextEntry
            val buffer = ByteArray(FileOps.DEFAULT_BUFFER)
            while (entry != null) {
                if (cancelled.get()) break
                report(entry.name, (doneBytes * 100 / totalBytes).toInt().coerceIn(0, 100), 100)
                val target = try {
                    safeResolve(destDir, entry.name)
                } catch (e: Exception) {
                    errors += "${entry.name}: ${e.message}"
                    entry = zf.nextEntry
                    continue
                }
                if (entry.isDirectory) {
                    WriteAccess.mkdirs(target)
                } else {
                    try {
                        WriteAccess.open(target).use { out ->
                            while (true) {
                                val read = zf.read(buffer)
                                if (read < 0) break
                                out.write(buffer, 0, read)
                                doneBytes += read
                                report(entry.name, (doneBytes * 100 / totalBytes).toInt().coerceIn(0, 100), 100)
                            }
                        }
                        entry.lastModifiedDate?.let { WriteAccess.touch(target, it.time) }
                    } catch (e: Exception) {
                        if (isPasswordError(e) || (!password.isNullOrEmpty() && isCorruptOrDecompressError(e))) {
                            target.delete()
                            throw if (password.isNullOrEmpty()) PasswordRequiredException() else WrongPasswordException()
                        }
                        errors += "${entry.name}: ${e.message}"
                    }
                }
                entry = zf.nextEntry
            }
        }
        return errors
    }

    private fun sevenZip(file: File, password: String?): SevenZFile =
        try {
            if (password.isNullOrEmpty()) SevenZFile(file) else SevenZFile(file, password.toCharArray())
        } catch (e: Exception) {
            if (isPasswordError(e) || (!password.isNullOrEmpty() && isCorruptOrDecompressError(e))) {
                throw if (password.isNullOrEmpty()) PasswordRequiredException() else WrongPasswordException()
            }
            throw e
        }

    // ---------------------------------------------------------------- TAR family

    private fun tarInput(file: File, format: ArchiveFormat): InputStream {
        val base = BufferedInputStream(file.inputStream(), FileOps.DEFAULT_BUFFER)
        return when (format) {
            ArchiveFormat.TAR_GZ -> GzipCompressorInputStream(base)
            ArchiveFormat.TAR_BZ2 -> BZip2CompressorInputStream(base)
            ArchiveFormat.TAR_XZ -> XZCompressorInputStream(base)
            else -> base
        }
    }

    private fun openTarFamily(
        file: File,
        format: ArchiveFormat,
        report: Reporter,
        cancelled: AtomicBoolean
    ): List<ArchiveNode> {
        if (format.isSingleStream) {
            val name = singleStreamName(file, format)
            return listOf(
                ArchiveNode(
                    name = name,
                    fullName = name,
                    isDirectory = false,
                    size = singleStreamSize(file, format),
                    packedSize = file.length(),
                    encrypted = false,
                    modified = file.lastModified()
                )
            )
        }
        val out = ArrayList<ArchiveNode>()
        TarArchiveInputStream(tarInput(file, format)).use { tin ->
            var entry: TarArchiveEntry? = tin.nextEntry
            var index = 0
            while (entry != null) {
                if (cancelled.get()) break
                index++
                report(entry.name, index, 0)
                out += ArchiveNode(
                    name = entry.name.trimEnd('/').substringAfterLast('/'),
                    fullName = entry.name,
                    isDirectory = entry.isDirectory,
                    size = entry.size,
                    packedSize = -1L,
                    encrypted = false,
                    modified = entry.lastModifiedDate?.time ?: 0L
                )
                entry = tin.nextEntry
            }
        }
        return out
    }

    private fun extractTarFamily(
        file: File,
        format: ArchiveFormat,
        destDir: File,
        report: Reporter,
        cancelled: AtomicBoolean
    ): List<String> {
        val errors = ArrayList<String>()
        if (format.isSingleStream) {
            val name = singleStreamName(file, format)
            val target = safeResolve(destDir, name)
            try {
                singleStreamInput(file, format).use { input ->
                    BufferedOutputStream(WriteAccess.open(target), FileOps.DEFAULT_BUFFER).use { out ->
                        input.copyTo(out, FileOps.DEFAULT_BUFFER)
                    }
                }
                report(name, 1, 1)
            } catch (e: Exception) {
                errors += "$name: ${e.message}"
            }
            return errors
        }
        TarArchiveInputStream(tarInput(file, format)).use { tin ->
            var entry: TarArchiveEntry? = tin.nextEntry
            var done = 0
            while (entry != null) {
                if (cancelled.get()) break
                done++
                report(entry.name, done, 0)
                val target = try {
                    safeResolve(destDir, entry.name)
                } catch (e: Exception) {
                    errors += "${entry.name}: ${e.message}"
                    entry = tin.nextEntry
                    continue
                }
                try {
                    if (entry.isDirectory) {
                        WriteAccess.mkdirs(target)
                    } else {
                        WriteAccess.open(target).use { out -> tin.copyTo(out, FileOps.DEFAULT_BUFFER) }
                    }
                } catch (e: Exception) {
                    errors += "${entry.name}: ${e.message}"
                }
                entry = tin.nextEntry
            }
        }
        return errors
    }

    private fun singleStreamName(file: File, format: ArchiveFormat): String {
        val n = file.name
        val suffix = "." + format.extension
        return if (n.lowercase().endsWith(suffix)) n.dropLast(suffix.length) else "$n.out"
    }

    private fun singleStreamSize(file: File, format: ArchiveFormat): Long =
        try {
            singleStreamInput(file, format).use { input ->
                var total = 0L
                val buf = ByteArray(FileOps.DEFAULT_BUFFER)
                while (true) {
                    val read = input.read(buf)
                    if (read < 0) break
                    total += read
                    if (total > MAX_PROBE) break
                }
                total
            }
        } catch (e: Exception) {
            -1L
        }

    private fun singleStreamInput(file: File, format: ArchiveFormat): InputStream {
        val base = BufferedInputStream(file.inputStream(), FileOps.DEFAULT_BUFFER)
        return when (format) {
            ArchiveFormat.GZIP -> GzipCompressorInputStream(base)
            ArchiveFormat.BZIP2 -> BZip2CompressorInputStream(base)
            ArchiveFormat.XZ -> XZCompressorInputStream(base)
            else -> base
        }
    }

    private fun createTar(
        sources: List<File>,
        dest: File,
        format: ArchiveFormat,
        report: Reporter,
        cancelled: AtomicBoolean
    ) {
        val files = ArrayList<CollectedFile>()
        for (src in sources) collectForTar(src, src.name, files, excludePath = dest.absolutePath)
        if (files.isEmpty()) error("Nothing to compress — select at least one file or folder")
        val totalBytes = files.sumOf { if (it.isDirectory) 0L else it.size.coerceAtLeast(0L) }.coerceAtLeast(1L)
        var doneBytes = 0L
        val raw = BufferedOutputStream(WriteAccess.open(dest), FileOps.DEFAULT_BUFFER)
        val compressed: OutputStream = when (format) {
            ArchiveFormat.TAR_GZ -> GzipCompressorOutputStream(raw)
            ArchiveFormat.TAR_BZ2 -> BZip2CompressorOutputStream(raw)
            ArchiveFormat.TAR_XZ -> XZCompressorOutputStream(raw)
            else -> raw
        }
        TarArchiveOutputStream(compressed).use { tout ->
            tout.setLongFileMode(TarArchiveOutputStream.LONGFILE_POSIX)
            tout.setBigNumberMode(TarArchiveOutputStream.BIGNUMBER_POSIX)
            for (item in files) {
                if (cancelled.get()) break
                report(item.name, (doneBytes * 100 / totalBytes).toInt().coerceIn(0, 100), 100)
                val entryName = if (item.isDirectory) "${item.name}/" else item.name
                val entry = if (item.file.canRead()) {
                    TarArchiveEntry(item.file, entryName)
                } else {
                    TarArchiveEntry(entryName).apply {
                        if (!item.isDirectory) size = item.size
                        if (item.modified > 0) modTime = Date(item.modified)
                    }
                }
                if (item.isDirectory) {
                    entry.size = 0
                    tout.putArchiveEntry(entry)
                    tout.closeArchiveEntry()
                } else {
                    entry.size = item.size
                    tout.putArchiveEntry(entry)
                    ReadAccess.open(item.file).use { input ->
                        copyWithProgress(input, tout, item.name, doneBytes, totalBytes, report) { added ->
                            doneBytes += added
                        }
                    }
                    tout.closeArchiveEntry()
                }
            }
        }
        WriteAccess.touch(dest, System.currentTimeMillis())
    }

    private data class CollectedFile(
        val file: File,
        val name: String,
        val isDirectory: Boolean,
        val size: Long,
        val modified: Long
    )

    private fun collectForTar(
        file: File,
        name: String,
        out: MutableList<CollectedFile>,
        excludePath: String? = null
    ) {
        if (excludePath != null && file.absolutePath == excludePath) return
        val isDir = ReadAccess.isDirectory(file)
        val size = if (isDir) 0L else ReadAccess.length(file)
        val modified = ReadAccess.lastModified(file)
        out += CollectedFile(file, name, isDir, size, modified)
        if (isDir) {
            ReadAccess.list(file)?.sortedBy { it.file.name }?.forEach { child ->
                collectForTar(child.file, "$name/${child.file.name}", out, excludePath)
            }
        }
    }

    private fun createSingleStream(
        sources: List<File>,
        dest: File,
        format: ArchiveFormat,
        report: Reporter,
        cancelled: AtomicBoolean
    ) {
        val src = sources.firstOrNull() ?: error("Nothing to compress")
        if (sources.size > 1 || ReadAccess.isDirectory(src)) {
            error("${format.label} holds a single file. Select one file, or use TAR.GZ.")
        }
        report(src.name, 0, 1)
        val raw = BufferedOutputStream(WriteAccess.open(dest), FileOps.DEFAULT_BUFFER)
        val out: OutputStream = when (format) {
            ArchiveFormat.GZIP -> GzipCompressorOutputStream(raw)
            ArchiveFormat.BZIP2 -> BZip2CompressorOutputStream(raw)
            ArchiveFormat.XZ -> XZCompressorOutputStream(raw)
            else -> raw
        }
        out.use { target ->
            ReadAccess.open(src).use { it.copyTo(target, FileOps.DEFAULT_BUFFER) }
        }
        report(src.name, 1, 1)
    }

    // ---------------------------------------------------------------- RAR (read only)

    private fun openRar(file: File, password: String?): List<ArchiveNode> {
        val archive = Archive(file)
        try {
            if (archive.isEncrypted && password.isNullOrEmpty()) throw PasswordRequiredException()
            if (!password.isNullOrEmpty()) archive.setPassword(password)
            val out = ArrayList<ArchiveNode>()
            archive.fileHeaders?.forEach { h ->
                out += ArchiveNode(
                    name = h.fileName.replace('\\', '/').trimEnd('/').substringAfterLast('/'),
                    fullName = h.fileName.replace('\\', '/'),
                    isDirectory = h.isDirectory,
                    size = h.unpSize,
                    packedSize = h.fullPackSize,
                    encrypted = h.isEncrypted,
                    modified = h.mTime?.time ?: 0L
                )
            }
            return out
        } finally {
            archive.close()
        }
    }

    private fun extractRar(
        file: File,
        password: String?,
        destDir: File,
        report: Reporter,
        cancelled: AtomicBoolean
    ): List<String> {
        val errors = ArrayList<String>()
        val archive = Archive(file)
        try {
            if (archive.isEncrypted && password.isNullOrEmpty()) throw PasswordRequiredException()
            if (!password.isNullOrEmpty()) archive.setPassword(password)
            val headers = archive.fileHeaders ?: emptyList()
            val totalBytes = headers.sumOf { it.unpSize.coerceAtLeast(0L) }.coerceAtLeast(1L)
            var doneBytes = 0L
            for (h in headers) {
                if (cancelled.get()) break
                val name = h.fileName.replace('\\', '/')
                report(name, (doneBytes * 100 / totalBytes).toInt().coerceIn(0, 100), 100)
                val target = try {
                    safeResolve(destDir, name)
                } catch (e: Exception) {
                    errors += "$name: ${e.message}"
                    continue
                }
                if (h.isDirectory) {
                    WriteAccess.mkdirs(target)
                    continue
                }
                try {
                    CountingOutputStream(WriteAccess.open(target)) { n ->
                        doneBytes += n
                        report(name, (doneBytes * 100 / totalBytes).toInt().coerceIn(0, 100), 100)
                    }.use { out -> archive.extractFile(h, out) }
                } catch (e: Exception) {
                    if (isPasswordError(e) || (!password.isNullOrEmpty() && (h.isEncrypted || isCorruptOrDecompressError(e)))) {
                        target.delete()
                        throw if (password.isNullOrEmpty()) PasswordRequiredException() else WrongPasswordException()
                    }
                    errors += "$name: ${e.message}"
                }
            }
        } finally {
            archive.close()
        }
        return errors
    }

    // ---------------------------------------------------------------- single entry

    /** Extracts one entry, used by preview and the text viewer. */
    fun extractEntry(
        file: File,
        format: ArchiveFormat,
        password: String?,
        entryName: String,
        dest: File
    ): Boolean {
        val name = entryName.replace('\\', '/').trimStart('/')
        return when (format) {
            ArchiveFormat.ZIP -> extractZipEntry(file, password, name, dest)
            ArchiveFormat.RAR -> if (Rar5Archive.isRar5(file)) {
                Rar5Archive.extractEntry(file, name, dest)
            } else {
                extractRarEntry(file, password, name, dest)
            }
            ArchiveFormat.SEVEN_ZIP -> extractSevenZipEntry(file, password, name, dest)
            else -> extractTarEntry(file, format, name, dest)
        }
    }

    private fun sameName(candidate: String?, name: String): Boolean =
        candidate != null && candidate.replace('\\', '/').trimStart('/') == name

    private fun copyStream(input: InputStream, dest: File) {
        BufferedOutputStream(WriteAccess.open(dest), FileOps.DEFAULT_BUFFER).use { out ->
            input.copyTo(out, FileOps.DEFAULT_BUFFER)
        }
    }

    private fun extractZipEntry(file: File, password: String?, name: String, dest: File): Boolean {
        val zip = zipFile(file, password)
        val header = try {
            zip.fileHeaders.firstOrNull { sameName(it.fileName, name) }
        } catch (e: Exception) {
            throw mapZipError(e, password)
        } ?: return false
        if (header.isDirectory) {
            WriteAccess.mkdirs(dest)
            return true
        }
        if (header.isEncrypted && password.isNullOrEmpty()) throw PasswordRequiredException()
        try {
            zip.getInputStream(header).use { copyStream(it, dest) }
        } catch (e: Exception) {
            dest.delete()
            throw mapZipError(e, password, header.isEncrypted)
        }
        return true
    }

    private fun extractRarEntry(file: File, password: String?, name: String, dest: File): Boolean {
        val archive = Archive(file)
        try {
            if (!password.isNullOrEmpty()) archive.setPassword(password)
            val header = archive.fileHeaders?.firstOrNull { sameName(it.fileName, name) } ?: return false
            if (header.isDirectory) {
                WriteAccess.mkdirs(dest)
                return true
            }
            if (header.isEncrypted && password.isNullOrEmpty()) throw PasswordRequiredException()
            try {
                WriteAccess.open(dest).use { archive.extractFile(header, it) }
            } catch (e: Exception) {
                dest.delete()
                if (isPasswordError(e) || (!password.isNullOrEmpty() && (header.isEncrypted || isCorruptOrDecompressError(e)))) {
                    throw if (password.isNullOrEmpty()) PasswordRequiredException() else WrongPasswordException()
                }
                throw e
            }
            return true
        } finally {
            archive.close()
        }
    }

    private fun extractSevenZipEntry(file: File, password: String?, name: String, dest: File): Boolean {
        sevenZip(file, password).use { zf ->
            var entry = zf.nextEntry
            val buffer = ByteArray(FileOps.DEFAULT_BUFFER)
            while (entry != null) {
                if (sameName(entry.name, name)) {
                    if (entry.isDirectory) {
                        WriteAccess.mkdirs(dest)
                        return true
                    }
                    try {
                        WriteAccess.open(dest).use { out ->
                            while (true) {
                                val read = zf.read(buffer)
                                if (read < 0) break
                                out.write(buffer, 0, read)
                            }
                        }
                    } catch (e: Exception) {
                        dest.delete()
                        if (isPasswordError(e) || (!password.isNullOrEmpty() && isCorruptOrDecompressError(e))) {
                            throw if (password.isNullOrEmpty()) PasswordRequiredException() else WrongPasswordException()
                        }
                        throw e
                    }
                    return true
                }
                entry = zf.nextEntry
            }
        }
        return false
    }

    private fun extractTarEntry(file: File, format: ArchiveFormat, name: String, dest: File): Boolean {
        if (format.isSingleStream) {
            if (singleStreamName(file, format) != name) return false
            singleStreamInput(file, format).use { copyStream(it, dest) }
            return true
        }
        TarArchiveInputStream(tarInput(file, format)).use { tin ->
            var entry: TarArchiveEntry? = tin.nextEntry
            while (entry != null) {
                if (sameName(entry.name, name)) {
                    if (entry.isDirectory) {
                        WriteAccess.mkdirs(dest)
                        return true
                    }
                    BufferedOutputStream(WriteAccess.open(dest), FileOps.DEFAULT_BUFFER).use { out ->
                        val buffer = ByteArray(FileOps.DEFAULT_BUFFER)
                        var remaining = entry.size
                        while (remaining > 0) {
                            val want = minOf(buffer.size.toLong(), remaining).toInt()
                            val read = tin.read(buffer, 0, want)
                            if (read < 0) break
                            out.write(buffer, 0, read)
                            remaining -= read
                        }
                    }
                    return true
                }
                entry = tin.nextEntry
            }
        }
        return false
    }

    /**
     * Extracts only the selected files/folders (relative to [innerBase]) into [destDir].
     * Detects password errors and throws [PasswordRequiredException] or [WrongPasswordException].
     */
    fun extractSelected(
        file: File,
        format: ArchiveFormat,
        password: String?,
        innerBase: String,
        selectedEntries: List<Pair<String, Boolean>>,
        destDir: File,
        report: Reporter,
        cancelled: AtomicBoolean
    ): List<String> {
        if (selectedEntries.isEmpty()) return emptyList()
        val normBase = innerBase.replace('\\', '/').trim('/')
        val basePrefix = if (normBase.isEmpty()) "" else "$normBase/"

        fun relPath(rawName: String): String? {
            val cleaned = rawName.replace('\\', '/').trimStart('/').trimEnd('/')
            if (cleaned.isEmpty()) return null
            val matched = selectedEntries.any { (selPath, isDir) ->
                val normSel = selPath.replace('\\', '/').trimStart('/').trimEnd('/')
                if (isDir) cleaned == normSel || cleaned.startsWith("$normSel/")
                else cleaned == normSel
            }
            if (!matched) return null
            val rel = if (basePrefix.isNotEmpty() && cleaned.startsWith(basePrefix)) {
                cleaned.removePrefix(basePrefix)
            } else {
                cleaned
            }
            return rel.ifEmpty { null }
        }

        val errors = ArrayList<String>()
        when (format) {
            ArchiveFormat.ZIP -> {
                val zip = zipFile(file, password)
                val headers = try {
                    zip.fileHeaders
                } catch (e: Exception) {
                    throw mapZipError(e, password)
                }
                val matchedHeaders = headers.mapNotNull { h -> relPath(h.fileName)?.let { h to it } }
                val totalBytes = matchedHeaders.sumOf { it.first.uncompressedSize.coerceAtLeast(0L) }.coerceAtLeast(1L)
                var doneBytes = 0L
                for ((h, rel) in matchedHeaders) {
                    if (cancelled.get()) break
                    report(rel, (doneBytes * 100 / totalBytes).toInt().coerceIn(0, 100), 100)
                    val target = try {
                        safeResolve(destDir, rel)
                    } catch (e: Exception) {
                        errors += "$rel: ${e.message}"
                        continue
                    }
                    if (h.isDirectory) {
                        WriteAccess.mkdirs(target)
                        continue
                    }
                    if (h.isEncrypted && password.isNullOrEmpty()) throw PasswordRequiredException()
                    try {
                        zip.getInputStream(h).use { input ->
                            BufferedOutputStream(WriteAccess.open(target), FileOps.DEFAULT_BUFFER).use { out ->
                                copyWithProgress(input, out, rel, doneBytes, totalBytes, report) { added ->
                                    doneBytes += added
                                }
                            }
                        }
                    } catch (e: Exception) {
                        target.delete()
                        if (isPasswordError(e) || (!password.isNullOrEmpty() && (h.isEncrypted || isCorruptOrDecompressError(e)))) {
                            throw if (password.isNullOrEmpty()) PasswordRequiredException() else WrongPasswordException()
                        }
                        errors += "$rel: ${e.message}"
                    }
                }
            }
            ArchiveFormat.SEVEN_ZIP -> {
                sevenZip(file, password).use { zf ->
                    var entry = zf.nextEntry
                    val buffer = ByteArray(FileOps.DEFAULT_BUFFER)
                    var done = 0
                    while (entry != null) {
                        if (cancelled.get()) break
                        val rel = relPath(entry.name)
                        if (rel == null) {
                            entry = zf.nextEntry
                            continue
                        }
                        done++
                        report(rel, done, 0)
                        val target = try {
                            safeResolve(destDir, rel)
                        } catch (e: Exception) {
                            errors += "$rel: ${e.message}"
                            entry = zf.nextEntry
                            continue
                        }
                        if (entry.isDirectory) {
                            WriteAccess.mkdirs(target)
                        } else {
                            try {
                                WriteAccess.open(target).use { out ->
                                    while (true) {
                                        val read = zf.read(buffer)
                                        if (read < 0) break
                                        out.write(buffer, 0, read)
                                    }
                                }
                            } catch (e: Exception) {
                                target.delete()
                                if (isPasswordError(e) || (!password.isNullOrEmpty() && isCorruptOrDecompressError(e))) {
                                    throw if (password.isNullOrEmpty()) PasswordRequiredException() else WrongPasswordException()
                                }
                                errors += "$rel: ${e.message}"
                            }
                        }
                        entry = zf.nextEntry
                    }
                }
            }
            ArchiveFormat.RAR -> {
                if (Rar5Archive.isRar5(file)) {
                    for ((selPath, isDir) in selectedEntries) {
                        if (cancelled.get()) break
                        if (isDir) continue
                        val rel = relPath(selPath) ?: continue
                        val target = safeResolve(destDir, rel)
                        report(rel, 1, 1)
                        try {
                            Rar5Archive.extractEntry(file, selPath.replace('\\', '/').trimStart('/'), target)
                        } catch (e: Exception) {
                            target.delete()
                            errors += "$rel: ${e.message}"
                        }
                    }
                } else {
                    val archive = Archive(file)
                    try {
                        if (!password.isNullOrEmpty()) archive.setPassword(password)
                        val headers = archive.fileHeaders ?: emptyList()
                        var done = 0
                        for (h in headers) {
                            if (cancelled.get()) break
                            val rel = relPath(h.fileName) ?: continue
                            done++
                            report(rel, done, 0)
                            val target = try {
                                safeResolve(destDir, rel)
                            } catch (e: Exception) {
                                errors += "$rel: ${e.message}"
                                continue
                            }
                            if (h.isDirectory) {
                                WriteAccess.mkdirs(target)
                                continue
                            }
                            if (h.isEncrypted && password.isNullOrEmpty()) throw PasswordRequiredException()
                            try {
                                WriteAccess.open(target).use { out -> archive.extractFile(h, out) }
                            } catch (e: Exception) {
                                target.delete()
                                if (isPasswordError(e) || (!password.isNullOrEmpty() && (h.isEncrypted || isCorruptOrDecompressError(e)))) {
                                    throw if (password.isNullOrEmpty()) PasswordRequiredException() else WrongPasswordException()
                                }
                                errors += "$rel: ${e.message}"
                            }
                        }
                    } finally {
                        archive.close()
                    }
                }
            }
            else -> {
                TarArchiveInputStream(tarInput(file, format)).use { tin ->
                    var entry: TarArchiveEntry? = tin.nextEntry
                    var done = 0
                    while (entry != null) {
                        if (cancelled.get()) break
                        val rel = relPath(entry.name)
                        if (rel == null) {
                            entry = tin.nextEntry
                            continue
                        }
                        done++
                        report(rel, done, 0)
                        val target = try {
                            safeResolve(destDir, rel)
                        } catch (e: Exception) {
                            errors += "$rel: ${e.message}"
                            entry = tin.nextEntry
                            continue
                        }
                        try {
                            if (entry.isDirectory) {
                                WriteAccess.mkdirs(target)
                            } else {
                                WriteAccess.open(target).use { out -> tin.copyTo(out, FileOps.DEFAULT_BUFFER) }
                            }
                        } catch (e: Exception) {
                            errors += "$rel: ${e.message}"
                        }
                        entry = tin.nextEntry
                    }
                }
            }
        }
        return errors
    }

    // ---------------------------------------------------------------- helpers

    /** Resolves [entryName] under [root], refusing absolute paths and `..` segments (zip-slip). */
    internal fun safeResolve(root: File, entryName: String): File {
        val cleaned = entryName.replace('\\', '/').trimStart('/')
        val parts = cleaned.split('/').filter { it.isNotEmpty() && it != "." }
        if (parts.any { it == ".." }) throw IllegalStateException("Unsafe path")
        var target = root
        for (part in parts) target = File(target, part)
        val rootPath = root.absolutePath
        if (!target.absolutePath.startsWith(rootPath) && target.absolutePath != rootPath) {
            throw IllegalStateException("Unsafe path")
        }
        return target
    }

    private fun copyWithProgress(
        input: InputStream,
        out: OutputStream,
        name: String,
        startBytes: Long,
        totalBytes: Long,
        report: Reporter,
        onAdded: (Long) -> Unit
    ) {
        val buffer = ByteArray(FileOps.DEFAULT_BUFFER)
        var current = startBytes
        var lastPct = -1
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            out.write(buffer, 0, read)
            current += read
            onAdded(read.toLong())
            val pct = (current * 100 / totalBytes).toInt().coerceIn(0, 100)
            if (pct != lastPct) {
                lastPct = pct
                report(name, pct, 100)
            }
        }
    }

    private class CountingInputStream(
        input: InputStream,
        private val onBytes: (Int) -> Unit
    ) : FilterInputStream(input) {
        override fun read(): Int {
            val b = super.read()
            if (b >= 0) onBytes(1)
            return b
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            val n = super.read(b, off, len)
            if (n > 0) onBytes(n)
            return n
        }
    }

    private class CountingOutputStream(
        out: OutputStream,
        private val onBytes: (Int) -> Unit
    ) : FilterOutputStream(out) {
        override fun write(b: Int) {
            out.write(b)
            onBytes(1)
        }

        override fun write(b: ByteArray, off: Int, len: Int) {
            out.write(b, off, len)
            if (len > 0) onBytes(len)
        }
    }

    private const val MAX_PROBE = 64L * 1024 * 1024
}
