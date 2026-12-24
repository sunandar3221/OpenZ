package org.openz.core.archive

import java.io.File

/**
 * RAR5 format detection delegated to the native Rust engine (`openz_engine`).
 */
internal object Rar5Archive {
    fun isRar5(file: File): Boolean = RustArchiveEngine.isRar5(file.absolutePath)
}
