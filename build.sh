#!/bin/sh
set -eu
cd "$(dirname "$0")"
root=$PWD
: "${JAVA_HOME:?Set JAVA_HOME to JDK 17+}"
: "${ANDROID_HOME:?Set ANDROID_HOME to the Android SDK}"
rev=4789aa4ed2fdfb4f6cfec8b8a3034b7f7f2a6c8a
sdk="$root/.tooling/sdk-$rev"
if [ ! -e "$sdk/.git" ]; then
    mkdir -p .tooling
    git clone --no-checkout https://github.com/jxlarrea/kiosk-satellite-plugins "$sdk"
    git -C "$sdk" checkout --detach "$rev"
fi
test "$(git -C "$sdk" rev-parse HEAD)" = "$rev"
python3 "$sdk/tools/build.py" --android-platform 35 "$root"
a="$ANDROID_HOME/platforms/android-35/android.jar"
cp="$root/dist/kiosk-plugin-sdk-1.jar:$a"
classes="$root/.tooling/test-classes"
mkdir -p "$classes"
"$JAVA_HOME/bin/javac" -cp "$cp" -d "$classes" src/local/tomtom/*.java tests/*.java
"$JAVA_HOME/bin/java" -ea -cp "$classes:$cp" MapCardsTest
PYTHONPATH="$sdk/tools" python3 -c '
import io, json, zipfile
from pathlib import Path
from community_plugins import validate_package
m = json.loads(Path("kiosk-satellite-plugin.json").read_text())
b = (Path("dist") / (m["id"] + "-" + m["version"] + ".zip")).read_bytes()
with zipfile.ZipFile(io.BytesIO(b)) as z:
    assert z.testzip() is None
    assert json.loads(z.read("kiosk-satellite-plugin.json")) == m
    with zipfile.ZipFile(io.BytesIO(z.read("plugin.jar"))) as jar:
        assert jar.read("classes.dex").startswith(b"dex\n")
validate_package(b, m)
print("PASS: package, manifest and DEX")
'
