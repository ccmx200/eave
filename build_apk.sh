#!/usr/bin/env bash
set -eu
BT="$HOME/android-sdk/android-8.1.0"
JAR="$BT/android.jar"
JDK=$(ls -d ~/tools/jdk-17*/bin | head -1)
export PATH="$JDK:$BT:$PATH"

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
export ROOT_DIR
ROOT="$ROOT_DIR/marginhome"
OUT="$ROOT_DIR/out"
rm -rf "$OUT"; mkdir -p "$OUT/gen" "$OUT/classes" "$OUT/stubclasses"

cd "$ROOT"

echo "== aapt package (resources + R.java) =="
aapt package -f -m -J "$OUT/gen" -M AndroidManifest.xml -S res -A assets -I "$JAR" -F "$OUT/base.apk"

echo "== javac stubs (sherpa-onnx API, runtime 由 classes2.dex 提供) =="
find stubs -name '*.java' > "$OUT/stub_sources.txt"
javac -source 7 -target 7 -bootclasspath "$JAR" -encoding UTF-8 -d "$OUT/stubclasses" @"$OUT/stub_sources.txt"

echo "== javac app =="
find src -name '*.java' > "$OUT/sources.txt"
find "$OUT/gen" -name '*.java' >> "$OUT/sources.txt"
javac -source 7 -target 7 -bootclasspath "$JAR" -classpath "$OUT/stubclasses" \
  -encoding UTF-8 -d "$OUT/classes" @"$OUT/sources.txt"

echo "== dx =="
dx --dex --min-sdk-version=27 --output="$OUT/classes.dex" "$OUT/classes"

echo "== package dex + jni libs into apk =="
cd "$OUT"
python3 - <<'EOF'
import zipfile, shutil, os
shutil.copyfile("base.apk", "unsigned.apk")
ROOT = os.environ["ROOT_DIR"] + "/marginhome"
with zipfile.ZipFile("unsigned.apk", "a", zipfile.ZIP_DEFLATED) as z:
    z.write("classes.dex", "classes.dex")
    pre = os.path.join(ROOT, "prebuilt", "classes2.dex")
    if os.path.exists(pre):
        z.write(pre, "classes2.dex")
    jni = os.path.join(ROOT, "jniLibs")
    for abi in os.listdir(jni):
        d = os.path.join(jni, abi)
        if not os.path.isdir(d):
            continue
        for f in os.listdir(d):
            if f.endswith(".so"):
                z.write(os.path.join(d, f), f"lib/{abi}/{f}")
print("apk entries added")
EOF

echo "== align + sign =="
[ -f "$HOME/android-sdk/debug.keystore" ] || keytool -genkeypair -keystore "$HOME/android-sdk/debug.keystore" \
  -alias androiddebugkey -storepass android -keypass android -keyalg RSA -keysize 2048 -validity 3650 \
  -dname "CN=Margin Home, O=DSH, C=CN" >/dev/null 2>&1
zipalign -f -p 4 unsigned.apk aligned.apk
apksigner sign --ks "$HOME/android-sdk/debug.keystore" --ks-pass pass:android --key-pass pass:android \
  --out margin-home.apk aligned.apk
ls -lh margin-home.apk
apksigner verify margin-home.apk && echo "SIGN_OK"
echo BUILD_OK
