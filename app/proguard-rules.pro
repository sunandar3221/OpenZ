# OpenZ is not obfuscated yet (release builds run without R8).
# Keep archive-engine reflection targets alive for future minified builds.
-keep class org.tukaani.xz.** { *; }
-keep class org.apache.commons.compress.** { *; }
-keep class net.lingala.zip4j.** { *; }
-keep class com.github.junrar.** { *; }
-dontwarn org.slf4j.**
-dontwarn javax.annotation.**
