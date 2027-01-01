#!/bin/bash
# Build RenderLokal.apk tanpa Android SDK Google / Gradle:
# paket Ubuntu open-source (default-jdk-headless aapt apksigner zipalign dalvik-exchange libandroid-23-java)
set -e; cd "$(dirname "$0")"
AJ=/usr/lib/android-sdk/platforms/android-23/android.jar
mkdir -p build/classes build/gen/com/minz/render

# Versi satu sumber: version.json (tidak perlu edit AndroidManifest/MainActivity).
VERSION_CODE=$(python3 -c "import json;print(json.load(open('version.json'))['versionCode'])")
VERSION_NAME=$(python3 -c "import json;print(json.load(open('version.json'))['versionName'])")
[ -n "$VERSION_CODE" ] && [ -n "$VERSION_NAME" ] || { echo "version.json tidak valid"; exit 1; }
sed -e "s/@VERSION_CODE@/$VERSION_CODE/g" -e "s/@VERSION_NAME@/$VERSION_NAME/g" \
    AndroidManifest.xml > build/AndroidManifest.xml
cat > build/gen/com/minz/render/BuildInfo.java <<EOF
package com.minz.render;

/** Dibuat otomatis oleh build.sh dari version.json - jangan edit manual. */
public final class BuildInfo {
    public static final int VERSION_CODE = $VERSION_CODE;
    public static final String VERSION_NAME = "$VERSION_NAME";
    private BuildInfo() {}
}
EOF

aapt package -f -m -J build/gen -M build/AndroidManifest.xml -S res -A assets -I $AJ
javac -encoding UTF-8 -source 8 -target 8 -bootclasspath $AJ -d build/classes \
    build/gen/com/minz/render/R.java build/gen/com/minz/render/BuildInfo.java \
    src/com/minz/render/MainActivity.java src/com/minz/render/RenderService.java
dalvik-exchange --dex --output=build/classes.dex build/classes
aapt package -f -M build/AndroidManifest.xml -S res -A assets -I $AJ -F build/unsigned.apk
(cd build && zip -q unsigned.apk classes.dex)
zipalign -f 4 build/unsigned.apk build/aligned.apk
[ -f build/debug.keystore ] || keytool -genkeypair -keystore build/debug.keystore -storepass android -keypass android -alias debug -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=Abe RenderLokal,O=Abe,C=ID"
apksigner sign --ks build/debug.keystore --ks-pass pass:android --key-pass pass:android --out RenderLokal.apk build/aligned.apk
apksigner verify RenderLokal.apk && echo OK RenderLokal.apk
