# OpenZ Teks: only Compose + app entry points are reachable reflectively.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
-keep class org.openz.text.MainActivity { *; }
