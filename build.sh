#!/bin/sh
# Builds build/MediaKaki.apk without Gradle, using the tools in .toolchain.
set -eu
cd "$(dirname "$0")"
T=.toolchain
rm -rf build/obj && mkdir -p build/obj/gen build/obj/classes build/obj/test build/obj/stubs build/obj/dex

$T/aapt2 compile --dir res -o build/obj/res.zip
$T/aapt2 link -o build/obj/linked.apk -I $T/android.jar --manifest AndroidManifest.xml \
    -A assets --java build/obj/gen --proguard build/obj/manifest.pro build/obj/res.zip

# Short names inside the APK; the app finds its resources by number.
$T/aapt2 optimize --shorten-resource-paths --collapse-resource-names \
    -o build/obj/unaligned.apk build/obj/linked.apk

# android.jar lacks the class the compiler wants to see for lambdas.
java -jar $T/ecj.jar -nowarn -source 1.8 -target 1.8 -d build/obj/stubs stubs/java/lang/invoke/LambdaMetafactory.java

java -jar $T/ecj.jar -nowarn -source 1.8 -target 1.8 -encoding UTF-8 -bootclasspath $T/android.jar:build/obj/stubs \
    -d build/obj/classes $(find src build/obj/gen -name '*.java')

# Host tests
java -jar $T/ecj.jar -nowarn -source 17 -target 17 -encoding UTF-8 -d build/obj/test \
    src/com/mediakaki/WidgetState.java src/com/mediakaki/Palette.java \
    src/com/mediakaki/Version.java src/com/mediakaki/GlowPath.java src/com/mediakaki/Lyrics.java src/com/mediakaki/Http.java \
    src/com/mediakaki/Timeline.java src/com/mediakaki/LyricsStore.java test/*.java
java -cp build/obj/test com.mediakaki.WidgetStateTest
java -cp build/obj/test com.mediakaki.PaletteTest
java -cp build/obj/test com.mediakaki.VersionTest
java -cp build/obj/test com.mediakaki.GlowPathTest
java -cp build/obj/test com.mediakaki.LyricsTest
java -cp build/obj/test com.mediakaki.TimelineTest
java -cp build/obj/test com.mediakaki.LyricsStoreTest

# R8, which is in d8.jar too, leaves out the code that is not used.
java -cp $T/d8.jar com.android.tools.r8.R8 --release --min-api 26 --lib $T/android.jar \
    --pg-conf proguard.pro --pg-conf build/obj/manifest.pro \
    --output build/obj/dex $(find build/obj/classes -name '*.class')
(cd build/obj && python3 -c 'import zipfile; zipfile.ZipFile("unaligned.apk","a",zipfile.ZIP_DEFLATED,compresslevel=9).write("dex/classes.dex","classes.dex")')
# -z packs everything compressed again with Zopfli, which is smaller and reads the same.
$T/zipalign -z -f 4 build/obj/unaligned.apk build/obj/aligned.apk

# A personal signing key, created once. Keep it: updates must be signed with the same key.
[ -f release.keystore ] || keytool -genkeypair -keystore release.keystore -storepass mediakaki \
    -keypass mediakaki -alias mediakaki -keyalg RSA -keysize 2048 -validity 10000 \
    -dname "CN=MediaKaki"
# Android 8, the oldest supported, does not need the v1 signature.
java -jar $T/apksigner.jar sign --v1-signing-enabled false --ks release.keystore --ks-pass pass:mediakaki \
    --out build/MediaKaki.apk build/obj/aligned.apk
java -jar $T/apksigner.jar verify build/MediaKaki.apk
ls -l build/MediaKaki.apk
