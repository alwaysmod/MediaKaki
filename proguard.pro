# Rules for R8, which leaves unused code out of the APK. The classes named in the manifest are
# kept by the rules aapt2 writes.

# Readable names and line numbers in crash logs, for some 4 KB.
-dontobfuscate
-keepattributes SourceFile,LineNumberTable
