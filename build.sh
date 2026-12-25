set -e
J=$(ls -d /usr/lib/android-sdk/platforms/*/android.jar | head -1)
rm -rf out; mkdir -p out/classes
javac -nowarn -encoding utf-8 -source 8 -target 8 -bootclasspath $J -d out/classes src/com/faheem/nova/*.java
dalvik-exchange --dex --min-sdk-version=26 --output=out/classes.dex out/classes
aapt package -f -M AndroidManifest.xml -S res -I $J -F out/u.apk
(cd out && zip -q u.apk classes.dex)
zipalign -f 4 out/u.apk out/a.apk
[ -f nova.keystore ] || keytool -genkeypair -keystore nova.keystore -storepass "$PASS" -keypass "$PASS" -alias nova -keyalg RSA -keysize 2048 -validity 10000 -dname CN=Nova
apksigner sign --ks nova.keystore --ks-pass env:PASS --out out/Nova.apk out/a.apk
apksigner verify --verbose out/Nova.apk | head -5
