package org.openz.ui

import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Android
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Public
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import coil.compose.AsyncImage
import coil.request.ImageRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.openz.core.archive.ArchiveFormat
import org.openz.core.archive.ArchiveService
import org.openz.core.model.EntryKind
import org.openz.core.model.FsEntry
import java.io.File

private val apkIconCache = LruCache<String, ImageBitmap>(120)
private val appIconCache = LruCache<String, ImageBitmap>(128)
private val missingAppIcons = java.util.Collections.synchronizedSet(HashSet<String>())
private val archiveThumbCache = LruCache<String, ImageBitmap>(80)
private val SPLIT_APK_EXTS = setOf("xapk", "apks", "apkm")

private fun isAppDataFolder(path: String): Boolean {
    val parent = path.substringBeforeLast('/', "").lowercase()
    return parent.endsWith("/android/data") ||
        parent.endsWith("/android/obb") ||
        parent.endsWith("/android/media")
}

@Composable
private fun rememberInstalledAppIcon(packageName: String): ImageBitmap? {
    val context = LocalContext.current
    if (packageName in missingAppIcons) return null
    val icon by produceState<ImageBitmap?>(initialValue = appIconCache.get(packageName), packageName) {
        if (value != null || packageName in missingAppIcons) return@produceState
        val loaded = withContext(Dispatchers.IO) {
            runCatching {
                context.packageManager.getApplicationIcon(packageName).toBitmap(64, 64).asImageBitmap()
            }.getOrNull()
        }
        if (loaded != null) {
            appIconCache.put(packageName, loaded)
            value = loaded
        } else {
            missingAppIcons.add(packageName)
        }
    }
    return icon
}

@Composable
private fun rememberArchiveImageThumb(archive: ArchiveState, entryPath: String): ImageBitmap? {
    val context = LocalContext.current
    val key = "${archive.file.absolutePath}:${archive.file.lastModified()}:$entryPath"
    val thumb by produceState<ImageBitmap?>(initialValue = archiveThumbCache.get(key), key) {
        if (value != null) return@produceState
        val loaded = withContext(Dispatchers.IO) {
            val dir = File(context.cacheDir, "thumbs").apply { mkdirs() }
            val temp = File(dir, "${key.hashCode().toUInt().toString(16)}.img")
            try {
                val ok = runCatching {
                    ArchiveService.extractEntry(archive.file, archive.format, archive.password, entryPath, temp)
                }.getOrDefault(false)
                if (!ok || !temp.exists()) return@withContext null
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(temp.absolutePath, bounds)
                var sample = 1
                while (bounds.outWidth / sample > 160 || bounds.outHeight / sample > 160) {
                    sample *= 2
                }
                val opts = BitmapFactory.Options().apply { inSampleSize = sample }
                BitmapFactory.decodeFile(temp.absolutePath, opts)?.asImageBitmap()
            } finally {
                temp.delete()
            }
        }
        if (loaded != null) {
            archiveThumbCache.put(key, loaded)
            value = loaded
        }
    }
    return thumb
}

@Composable
private fun rememberApkIcon(path: String, modified: Long): ImageBitmap? {
    val context = LocalContext.current
    val key = "$path:$modified"
    val icon by produceState<ImageBitmap?>(initialValue = apkIconCache.get(key), key) {
        if (value != null) return@produceState
        val loaded = withContext(Dispatchers.IO) {
            runCatching {
                val pm = context.packageManager
                @Suppress("DEPRECATION")
                val pkgInfo = pm.getPackageArchiveInfo(path, 0) ?: return@runCatching null
                val appInfo = pkgInfo.applicationInfo ?: return@runCatching null
                appInfo.sourceDir = path
                appInfo.publicSourceDir = path
                pm.getApplicationIcon(appInfo).toBitmap(96, 96).asImageBitmap()
            }.getOrNull()
        }
        if (loaded != null) {
            apkIconCache.put(key, loaded)
            value = loaded
        }
    }
    return icon
}

@Composable
fun ParentFolderIcon(size: Dp) {
    Box(modifier = Modifier.size(size), contentAlignment = Alignment.Center) {
        FolderCanvas(Modifier.fillMaxSize())
        Icon(
            imageVector = Icons.Filled.ArrowUpward,
            contentDescription = null,
            tint = Color(0xFF6BBF3B),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = size * 0.14f, bottom = size * 0.16f)
                .size(size * 0.42f)
        )
    }
}

@Composable
fun EntryLeadingIcon(entry: FsEntry, inArchive: Boolean, size: Dp, archive: ArchiveState? = null) {
    val context = LocalContext.current
    val ext = remember(entry.name) { entry.name.substringAfterLast('.', "").lowercase() }
    Box(modifier = Modifier.size(size), contentAlignment = Alignment.Center) {
        when {
            !inArchive && entry.kind == EntryKind.IMAGE -> {
                val imageRequest = remember(entry.path, entry.modified) {
                    ImageRequest.Builder(context)
                        .data(if (entry.path.startsWith("content://")) android.net.Uri.parse(entry.path) else File(entry.path))
                        .size(128, 128)
                        .crossfade(false)
                        .build()
                }
                AsyncImage(
                    model = imageRequest,
                    contentDescription = null,
                    modifier = Modifier
                        .size(size * 0.92f)
                        .clip(RoundedCornerShape(6.dp)),
                    contentScale = ContentScale.Crop
                )
            }
            inArchive && archive != null && entry.kind == EntryKind.IMAGE -> {
                val thumb = rememberArchiveImageThumb(archive, entry.path)
                if (thumb != null) {
                    Image(
                        bitmap = thumb,
                        contentDescription = null,
                        modifier = Modifier
                            .size(size * 0.92f)
                            .clip(RoundedCornerShape(6.dp)),
                        contentScale = ContentScale.Crop
                    )
                } else {
                    FileDocIcon(size = size, kind = entry.kind, ext = ext)
                }
            }
            entry.isDirectory -> {
                FolderCanvas(Modifier.fillMaxSize())
                val appIcon = if (!inArchive && isAppDataFolder(entry.path)) {
                    rememberInstalledAppIcon(entry.name)
                } else {
                    null
                }
                if (appIcon != null) {
                    Image(
                        bitmap = appIcon,
                        contentDescription = null,
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(end = size * 0.14f, bottom = size * 0.16f)
                            .size(size * 0.42f)
                            .clip(RoundedCornerShape(4.dp)),
                        contentScale = ContentScale.Crop
                    )
                } else {
                    folderBadge(entry.name)?.let { badge ->
                        Icon(
                            imageVector = badge,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(end = size * 0.15f, bottom = size * 0.17f)
                                .size(size * 0.35f)
                        )
                    }
                }
            }
            ext == "apk" && !inArchive -> {
                val apkIcon = rememberApkIcon(entry.path, entry.modified)
                if (apkIcon != null) {
                    Image(
                        bitmap = apkIcon,
                        contentDescription = null,
                        modifier = Modifier
                            .size(size * 0.92f)
                            .clip(RoundedCornerShape(8.dp)),
                        contentScale = ContentScale.Crop
                    )
                } else {
                    DogEarDocIcon(
                        size = size,
                        bodyColor = Color(0xFF3DDC84),
                        foldColor = Color(0xFF28B463),
                        ribbonColor = Color(0xFF1E8449),
                        ribbonText = "APK",
                        centerIcon = Icons.Filled.Android
                    )
                }
            }
            ext in SPLIT_APK_EXTS -> {
                DogEarDocIcon(
                    size = size,
                    bodyColor = Color(0xFF3DDC84),
                    foldColor = Color(0xFF28B463),
                    ribbonColor = Color(0xFF1E8449),
                    ribbonText = ext.uppercase(),
                    centerIcon = Icons.Filled.Android
                )
            }
            entry.kind == EntryKind.ARCHIVE -> {
                ArchiveDocIcon(size = size, format = entry.format, ext = ext)
            }
            else -> {
                FileDocIcon(size = size, kind = entry.kind, ext = ext)
            }
        }
        if (entry.encrypted) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .size(18.dp)
                    .clip(CircleShape)
                    .background(Color(0xFF1E1E24))
                    .border(1.5.dp, Color(0xFFB5B0EB), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Filled.Lock,
                    contentDescription = "Encrypted",
                    tint = Color(0xFFFFB300),
                    modifier = Modifier.size(11.dp)
                )
            }
        }
    }
}

@Composable
private fun FolderCanvas(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val topOffset = h * 0.10f
        val bodyTop = h * 0.22f
        val bodyH = h * 0.70f
        val radius = w * 0.10f

        // Darker amber tab at top-left
        drawRoundRect(
            color = Color(0xFFD98C16),
            topLeft = Offset(0f, topOffset),
            size = Size(w * 0.44f, h * 0.24f),
            cornerRadius = CornerRadius(radius * 0.8f, radius * 0.8f)
        )
        // Main warm amber folder body
        drawRoundRect(
            color = Color(0xFFF5A623),
            topLeft = Offset(0f, bodyTop),
            size = Size(w, bodyH),
            cornerRadius = CornerRadius(radius, radius)
        )
    }
}

@Composable
private fun ArchiveDocIcon(size: Dp, format: ArchiveFormat?, ext: String) {
    val tag = when (format) {
        ArchiveFormat.SEVEN_ZIP -> "7Z"
        ArchiveFormat.ZIP -> if (ext == "jar" || ext == "cbz" || ext == "apk") ext.uppercase() else "ZIP"
        ArchiveFormat.RAR -> "RAR"
        ArchiveFormat.TAR -> "TAR"
        ArchiveFormat.TAR_GZ -> "TGZ"
        ArchiveFormat.TAR_BZ2 -> "TBZ"
        ArchiveFormat.TAR_XZ -> "TXZ"
        ArchiveFormat.TAR_ZST -> "TZST"
        ArchiveFormat.TAR_LZ4 -> "TLZ4"
        ArchiveFormat.GZIP -> "GZ"
        ArchiveFormat.BZIP2 -> "BZ2"
        ArchiveFormat.XZ -> "XZ"
        ArchiveFormat.ZSTD -> "ZST"
        ArchiveFormat.LZ4 -> "LZ4"
        null -> ext.uppercase().take(4).ifEmpty { "ARC" }
    }
    val (body, fold, ribbon) = when (format) {
        ArchiveFormat.SEVEN_ZIP -> Triple(Color(0xFFF59E0B), Color(0xFFD97706), Color(0xFFB45309))
        ArchiveFormat.ZIP -> Triple(Color(0xFFFB923C), Color(0xFFEA580C), Color(0xFFC2410C))
        ArchiveFormat.RAR -> Triple(Color(0xFFE65100), Color(0xFFBF360C), Color(0xFF8D2B08))
        else -> Triple(Color(0xFF00897B), Color(0xFF00695C), Color(0xFF004D40))
    }

    Box(
        modifier = Modifier.size(width = size * 0.82f, height = size * 0.96f),
        contentAlignment = Alignment.BottomCenter
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = this.size.width
            val h = this.size.height
            val foldSize = w * 0.28f
            val r = w * 0.12f

            val docPath = Path().apply {
                moveTo(r, 0f)
                lineTo(w - foldSize, 0f)
                lineTo(w, foldSize)
                lineTo(w, h - r)
                lineTo(w, h)
                lineTo(0f, h)
                lineTo(0f, r)
                close()
            }
            drawPath(docPath, body)

            val foldPath = Path().apply {
                moveTo(w - foldSize, 0f)
                lineTo(w, foldSize)
                lineTo(w - foldSize, foldSize)
                close()
            }
            drawPath(foldPath, fold)

            // Alternating zipper teeth down center-left
            val zipX = w * 0.34f
            val toothW = w * 0.11f
            val toothH = h * 0.055f
            var y = h * 0.14f
            var left = true
            while (y < h * 0.56f) {
                drawRect(
                    color = Color.White.copy(alpha = 0.88f),
                    topLeft = Offset(if (left) zipX - toothW else zipX, y),
                    size = Size(toothW, toothH)
                )
                y += toothH * 1.45f
                left = !left
            }
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(bottomStart = 4.dp, bottomEnd = 4.dp))
                .background(ribbon)
                .padding(vertical = 2.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = tag,
                color = Color.White,
                fontSize = 8.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun FileDocIcon(size: Dp, kind: EntryKind, ext: String) {
    when {
        ext == "apk" -> DogEarDocIcon(
            size = size,
            bodyColor = Color(0xFF3DDC84),
            foldColor = Color(0xFF28B463),
            ribbonColor = Color(0xFF1E8449),
            ribbonText = "APK",
            centerIcon = Icons.Filled.Android
        )
        ext in CODE_EXTS -> DogEarDocIcon(
            size = size,
            bodyColor = Color(0xFFC8CCD0),
            foldColor = Color(0xFFA0A5AB),
            centerText = "</>",
            centerTextColor = Color(0xFF5A5F66)
        )
        ext == "html" || ext == "htm" || ext == "xhtml" -> DogEarDocIcon(
            size = size,
            bodyColor = Color(0xFF6B93B8),
            foldColor = Color(0xFF527799),
            centerIcon = Icons.Filled.Public
        )
        ext == "pdf" -> DogEarDocIcon(
            size = size,
            bodyColor = Color(0xFFE53935),
            foldColor = Color(0xFFC62828),
            ribbonColor = Color(0xFFB71C1C),
            ribbonText = "PDF"
        )
        ext == "doc" || ext == "docx" -> DogEarDocIcon(
            size = size,
            bodyColor = Color(0xFF2B7DE9),
            foldColor = Color(0xFF1D62BF),
            ribbonColor = Color(0xFF154A94),
            ribbonText = ext.uppercase()
        )
        ext == "xls" || ext == "xlsx" -> DogEarDocIcon(
            size = size,
            bodyColor = Color(0xFF2E7D32),
            foldColor = Color(0xFF1B5E20),
            ribbonColor = Color(0xFF144517),
            ribbonText = ext.uppercase()
        )
        ext == "ppt" || ext == "pptx" -> DogEarDocIcon(
            size = size,
            bodyColor = Color(0xFFE65100),
            foldColor = Color(0xFFBF360C),
            ribbonColor = Color(0xFF8D2B08),
            ribbonText = ext.uppercase()
        )
        kind == EntryKind.IMAGE -> DogEarDocIcon(
            size = size,
            bodyColor = Color(0xFF4FC3F7),
            foldColor = Color(0xFF29B6F6),
            centerIcon = Icons.Filled.PhotoLibrary
        )
        kind == EntryKind.AUDIO -> DogEarDocIcon(
            size = size,
            bodyColor = Color(0xFFA828C8),
            foldColor = Color(0xFF8E24AA),
            centerIcon = Icons.Filled.MusicNote
        )
        kind == EntryKind.VIDEO -> DogEarDocIcon(
            size = size,
            bodyColor = Color(0xFF7E57C2),
            foldColor = Color(0xFF5E35B1),
            centerIcon = Icons.Filled.Movie
        )
        kind == EntryKind.TEXT -> DogEarDocIcon(
            size = size,
            bodyColor = Color(0xFFC8CCD0),
            foldColor = Color(0xFFA0A5AB),
            centerIcon = Icons.Filled.Description,
            centerIconTint = Color(0xFF5A5F66)
        )
        else -> DogEarDocIcon(
            size = size,
            bodyColor = Color(0xFF8B949E),
            foldColor = Color(0xFF6E7681),
            ribbonColor = Color(0xFF484F58),
            ribbonText = ext.uppercase().take(4).ifEmpty { "FILE" }
        )
    }
}

@Composable
private fun DogEarDocIcon(
    size: Dp,
    bodyColor: Color,
    foldColor: Color,
    ribbonColor: Color? = null,
    ribbonText: String? = null,
    centerIcon: ImageVector? = null,
    centerIconTint: Color = Color.White,
    centerText: String? = null,
    centerTextColor: Color = Color.White
) {
    Box(
        modifier = Modifier.size(width = size * 0.82f, height = size * 0.96f),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = this.size.width
            val h = this.size.height
            val foldSize = w * 0.28f

            val docPath = Path().apply {
                moveTo(0f, 0f)
                lineTo(w - foldSize, 0f)
                lineTo(w, foldSize)
                lineTo(w, h)
                lineTo(0f, h)
                close()
            }
            drawPath(docPath, bodyColor)

            val foldPath = Path().apply {
                moveTo(w - foldSize, 0f)
                lineTo(w, foldSize)
                lineTo(w - foldSize, foldSize)
                close()
            }
            drawPath(foldPath, foldColor)
        }
        if (centerIcon != null) {
            Icon(
                imageVector = centerIcon,
                contentDescription = null,
                tint = centerIconTint,
                modifier = Modifier
                    .padding(bottom = if (ribbonText != null) 8.dp else 0.dp)
                    .size(size * 0.42f)
            )
        } else if (centerText != null) {
            Text(
                text = centerText,
                color = centerTextColor,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold
            )
        }
        if (ribbonColor != null && ribbonText != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(ribbonColor)
                    .padding(vertical = 2.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = ribbonText,
                    color = Color.White,
                    fontSize = 7.5.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1
                )
            }
        }
    }
}

private val CODE_EXTS = setOf(
    "json", "xml", "kt", "kts", "java", "js", "ts", "py", "c", "cpp", "h",
    "sh", "bat", "gradle", "yml", "yaml", "toml", "sql", "css", "pro"
)

private fun folderBadge(name: String): ImageVector? = when (name.lowercase()) {
    "download", "downloads" -> Icons.Filled.Download
    "documents" -> Icons.Filled.Description
    "pictures", "dcim", "camera" -> Icons.Filled.PhotoLibrary
    "movies" -> Icons.Filled.Movie
    "music" -> Icons.Filled.MusicNote
    "android" -> Icons.Filled.Android
    else -> null
}
