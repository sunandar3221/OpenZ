package org.openz.text

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import org.openz.core.fs.WriteAccess
import java.io.File
import java.nio.charset.Charset
import java.nio.charset.StandardCharsets

/** File access for the editor. Text is capped so a 500 MB log cannot kill the app. */
internal object TextFiles {

    const val MAX_BYTES = 2 * 1024 * 1024

    class Loaded(
        val name: String,
        val text: String,
        val charset: Charset,
        val bom: Boolean,
        val truncated: Boolean
    )

    fun displayName(context: Context, uri: Uri): String? {
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull()?.takeIf { it.isNotBlank() }?.let { return it }
        return uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
    }

    fun load(context: Context, uri: Uri): Loaded? {
        val name = displayName(context, uri) ?: "document.txt"
        val bytes = runCatching {
            context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
        }.getOrNull() ?: return null
        return decode(name, bytes)
    }

    fun load(file: File): Loaded? {
        val bytes = runCatching { file.inputStream().use { it.readBytes() } }.getOrNull() ?: return null
        return decode(file.name.ifEmpty { "document.txt" }, bytes)
    }

    fun write(context: Context, uri: Uri, text: String, charset: Charset, bom: Boolean): Boolean {
        val payload = encode(text, charset, bom)
        for (mode in arrayOf("wt", "w", "rwt")) {
            val ok = runCatching {
                context.contentResolver.openOutputStream(uri, mode)?.use { out ->
                    out.write(payload)
                } ?: error("No output stream")
            }.isSuccess
            if (ok) return true
        }
        return false
    }

    /** Plain-file save. Routed through [WriteAccess] so protected paths go via the shell. */
    fun write(file: File, text: String, charset: Charset, bom: Boolean): Boolean =
        runCatching { WriteAccess.open(file).use { it.write(encode(text, charset, bom)) } }.isSuccess

    fun humanSize(bytes: Long): String {
        if (bytes < 1024) return "$bytes B"
        val units = arrayOf("KB", "MB", "GB")
        var value = bytes.toDouble()
        var unit = -1
        while (value >= 1024 && unit < units.lastIndex) {
            value /= 1024
            unit++
        }
        val rounded = (value * 10).toInt() / 10.0
        val text = if (rounded == rounded.toLong().toDouble()) rounded.toLong().toString() else rounded.toString()
        return "$text ${units[unit]}"
    }

    private fun decode(name: String, raw: ByteArray): Loaded {
        val truncated = raw.size > MAX_BYTES
        val bytes = if (truncated) raw.copyOf(MAX_BYTES) else raw
        val (charset, offset, bom) = when {
            bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte() ->
                Triple(StandardCharsets.UTF_8, 3, true)
            bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte() ->
                Triple(StandardCharsets.UTF_16LE, 2, true)
            bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte() ->
                Triple(StandardCharsets.UTF_16BE, 2, true)
            else -> Triple(StandardCharsets.UTF_8, 0, false)
        }
        val text = String(bytes, offset, bytes.size - offset, charset)
        return Loaded(name, text, charset, bom, truncated)
    }

    private fun encode(text: String, charset: Charset, bom: Boolean): ByteArray {
        val body = text.toByteArray(charset)
        if (!bom) return body
        val prefix = when (charset) {
            StandardCharsets.UTF_16LE -> byteArrayOf(0xFF.toByte(), 0xFE.toByte())
            StandardCharsets.UTF_16BE -> byteArrayOf(0xFE.toByte(), 0xFF.toByte())
            else -> byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())
        }
        return prefix + body
    }
}
