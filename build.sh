#!/bin/bash
# Build RenderLokal.apk tanpa Android SDK Google / Gradle:
# paket Ubuntu open-source (default-jdk-headless aapt apksigner zipalign dalvik-exchange libandroid-23-java)
set -e; cd "$(dirname "$0")"
AJ=/usr/lib/android-sdk/platforms/android-23/android.jar
mkdir -p build/classes build/gen
aapt package -f -m -J build/gen -M AndroidManifest.xml -S res -A assets -I $AJ
javac -encoding UTF-8 -source 8 -target 8 -bootclasspath $AJ -d build/classes build/gen/com/minz/render/R.java src/com/minz/render/MainActivity.java src/com/minz/render/RenderService.java
dalvik-exchange --dex --output=build/classes.dex build/classes
aapt package -f -M AndroidManifest.xml -S res -A assets -I $AJ -F build/unsigned.apk
(cd build && zip -q unsigned.apk classes.dex)
zipalign -f 4 build/unsigned.apk build/aligned.apk
[ -f build/debug.keystore ] || keytool -genkeypair -keystore build/debug.keystore -storepass android -keypass android -alias debug -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=Abe RenderLokal,O=Abe,C=ID"
apksigner sign --ks build/debug.keystore --ks-pass pass:android --key-pass pass:android --out RenderLokal.apk build/aligned.apk
apksigner verify RenderLokal.apk && echo OK RenderLokal.apk
