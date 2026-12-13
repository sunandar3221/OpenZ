# OpenZ release builds run through R8 (minify + resource shrinking).
# Archive engines and the Shizuku user service are reached by class name, so keep them.

-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Entry points
-keep class org.openz.MainActivity { *; }
-keep class org.openz.OpenZApplication { *; }

# Shizuku user service: instantiated by name inside a process started by Shizuku
-keep class org.openz.core.priv.ShellService { *; }
-keep class org.openz.shell.** { *; }

# Plugin API: implemented and consumed across APKs, so the transaction ids must survive R8
-keep class org.openz.plugin.** { *; }
-keep class org.openz.core.plugin.** { *; }

# Archive engines
-keep class net.lingala.zip4j.** { *; }
-keep class org.apache.commons.compress.** { *; }
-keep class org.tukaani.xz.** { *; }
-keep class com.github.junrar.** { *; }
-keep class me.zhanghai.android.libarchive.** { *; }
-dontwarn org.slf4j.**
-dontwarn javax.annotation.**
-dontwarn org.apache.commons.compress.**
# Optional Commons Compress backends that are not bundled.
-dontwarn org.tukaani.xz.**
-dontwarn com.github.luben.zstd.**
-dontwarn org.brotli.**
-dontwarn com.aayushatharva.brotli4j.**
-dontwarn org.osgi.**
-dontwarn org.apache.hadoop.**

# Shizuku / Sui
-keep class rikka.shizuku.** { *; }
-keep class rikka.sui.** { *; }
-keep class moe.shizuku.** { *; }

# Coil / OkHttp
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
