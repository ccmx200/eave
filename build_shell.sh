#!/usr/bin/env bash
set -eu
BT="$HOME/android-sdk/android-8.1.0"
JAR="$BT/android.jar"
JDK=$(ls -d ~/tools/jdk-17*/bin | head -1)
export PATH="$JDK:$BT:$PATH"

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT="$ROOT_DIR/shell"
OUT="$ROOT_DIR/shell/out"
rm -rf "$OUT"; mkdir -p "$OUT/gen" "$OUT/classes"

cd "$ROOT"
echo "== aapt =="
aapt package -f -m -J "$OUT/gen" -M AndroidManifest.xml -S res -A assets -I "$JAR" -F "$OUT/base.apk"

echo "== javac =="
find src -name '*.java' > "$OUT/sources.txt"
find "$OUT/gen" -name '*.java' >> "$OUT/sources.txt"
javac -source 7 -target 7 -bootclasspath "$JAR" -encoding UTF-8 \
  -d "$OUT/classes" @"$OUT/sources.txt"

echo "== dx =="
dx --dex --min-sdk-version=27 --output="$OUT/classes.dex" "$OUT/classes"

echo "== package =="
cd "$OUT"
python3 - <<'EOF'
import zipfile, shutil
shutil.copyfile("base.apk", "unsigned.apk")
with zipfile.ZipFile("unsigned.apk", "a", zipfile.ZIP_DEFLATED) as z:
    z.write("classes.dex", "classes.dex")
print("dex added")
EOF

echo "== align + sign =="
[ -f "$HOME/android-sdk/debug.keystore" ] || keytool -genkeypair -keystore "$HOME/android-sdk/debug.keystore" \
  -alias androiddebugkey -storepass android -keypass android -keyalg RSA -keysize 2048 -validity 3650 \
  -dname "CN=Margin Shell, O=DSH, C=CN" >/dev/null 2>&1
zipalign -f -p 4 unsigned.apk aligned.apk
apksigner sign --ks "$HOME/android-sdk/debug.keystore" --ks-pass pass:android --key-pass pass:android \
  --out margin-shell.apk aligned.apk
ls -lh margin-shell.apk
apksigner verify margin-shell.apk && echo SIGN_OK
echo BUILD_OK
