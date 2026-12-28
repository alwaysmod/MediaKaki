#!/bin/sh
# Downloads what build.sh needs into .toolchain (Linux x86-64). The Android SDK parts come from
# Google and are under its licence: https://developer.android.com/studio/terms
set -eu
cd "$(dirname "$0")"
T=.toolchain
G=https://dl.google.com/android/repository
mkdir -p $T/lib64 $T/tmp

# get <url> <file> <sha1>
get() {
    curl -sSfL -o "$2" "$1"
    echo "$3  $2" | sha1sum -c --quiet -
}

# take <zip> <path in zip> <destination>
take() {
    python3 -I -c 'import sys,zipfile; open(sys.argv[3],"wb").write(zipfile.ZipFile(sys.argv[1]).read(sys.argv[2]))' "$@"
}

get $G/build-tools_r35_linux.zip $T/tmp/build-tools.zip 2cfaa0bbb2336e9ec18ed3ecea84fa2e2af607bc
get $G/platform-34-ext7_r03.zip $T/tmp/platform.zip 1f2e9478d6a7601425ceaa553311dc43191f103d
get $G/platform-tools_r37.0.3-linux.zip $T/tmp/platform-tools.zip e1579b288a7ae4e9bc28dedec6a154d78b3c04ed
get https://repo1.maven.org/maven2/org/eclipse/jdt/ecj/3.33.0/ecj-3.33.0.jar $T/ecj.jar \
    4041d27ffea3c9351e3121f9bfe94dea4723d583

B=android-15
take $T/tmp/build-tools.zip $B/aapt2 $T/aapt2
take $T/tmp/build-tools.zip $B/zipalign $T/zipalign
take $T/tmp/build-tools.zip $B/lib64/libc++.so $T/lib64/libc++.so
take $T/tmp/build-tools.zip $B/lib/d8.jar $T/d8.jar
take $T/tmp/build-tools.zip $B/lib/apksigner.jar $T/apksigner.jar
take $T/tmp/platform.zip android-34/android.jar $T/android.jar
take $T/tmp/platform-tools.zip platform-tools/adb $T/adb
chmod +x $T/aapt2 $T/zipalign $T/adb
rm -rf $T/tmp
echo "Toolchain ready in $T"
