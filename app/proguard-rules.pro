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

# Rust JNI archive engine & callbacks/exceptions called from native code
-keep class org.openz.core.archive.RustArchiveEngine { *; }
-keep interface org.openz.core.archive.NativeProgressCallback { *; }
-keep class * implements org.openz.core.archive.NativeProgressCallback { *; }
-keep class org.openz.core.archive.PasswordRequiredException { *; }
-keep class org.openz.core.archive.WrongPasswordException { *; }
-keep class org.openz.core.archive.UnsupportedEncryptionException { *; }
-keep class org.openz.core.archive.UnsupportedFormatException { *; }

# Shizuku / Sui
-keep class rikka.shizuku.** { *; }
-keep class rikka.sui.** { *; }
-keep class moe.shizuku.** { *; }

# Coil / OkHttp
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
