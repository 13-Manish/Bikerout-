#!/usr/bin/env bash
set -euo pipefail

BIKEROUTE_SOURCE="${1:-$(pwd)}"
HEADUNIT_ROOT="${2:-$(pwd)/headunit-build}"

test -f "$BIKEROUTE_SOURCE/app/src/main/java/com/emperorunknown/bikeroute/MainActivity.java"
test -f "$HEADUNIT_ROOT/app/build.gradle.kts"
test -f "$HEADUNIT_ROOT/LICENSE"

# Bring BikeRoute's existing dashboard, navigation and notification code into the
# receiver application's source set. The receiver remains the upstream, real AAP engine.
mkdir -p "$HEADUNIT_ROOT/app/src/main/java/com"
cp -R "$BIKEROUTE_SOURCE/app/src/main/java/com/emperorunknown" "$HEADUNIT_ROOT/app/src/main/java/com/"
mkdir -p "$HEADUNIT_ROOT/app/src/main/res/drawable"
cp "$BIKEROUTE_SOURCE/app/src/main/res/drawable/ic_bikeroute.xml" "$HEADUNIT_ROOT/app/src/main/res/drawable/ic_bikeroute.xml"

python3 - "$HEADUNIT_ROOT/app/src/main/AndroidManifest.xml" <<'PY'
import sys
import xml.etree.ElementTree as ET

path = sys.argv[1]
A = "{http://schemas.android.com/apk/res/android}"
ET.register_namespace("android", "http://schemas.android.com/apk/res/android")
ET.register_namespace("tools", "http://schemas.android.com/tools")
tree = ET.parse(path)
root = tree.getroot()
app = root.find("application")
if app is None:
    raise SystemExit("Open Headunit manifest has no application element")

app.set(A + "label", "BikeRoute")
app.set(A + "icon", "@drawable/ic_bikeroute")
app.set(A + "roundIcon", "@drawable/ic_bikeroute")

# BikeRoute is the user-facing launcher; Open Headunit remains available from its
# dashboard action as the native wireless receiver/configuration screen.
for activity in app.findall("activity"):
    if activity.get(A + "name") == ".main.MainActivity":
        for filt in list(activity.findall("intent-filter")):
            has_launcher = any(
                child.tag == "category" and child.get(A + "name") == "android.intent.category.LAUNCHER"
                for child in list(filt)
            )
            if has_launcher:
                activity.remove(filt)

def ensure_permission(name):
    for node in root.findall("uses-permission"):
        if node.get(A + "name") == name:
            return
    ET.SubElement(root, "uses-permission", {A + "name": name})

for permission in (
    "android.permission.BLUETOOTH",
    "android.permission.BLUETOOTH_ADMIN",
    "android.permission.ACCESS_FINE_LOCATION",
    "android.permission.ACCESS_COARSE_LOCATION",
):
    ensure_permission(permission)

bike = ET.SubElement(app, "activity", {
    A + "name": "com.emperorunknown.bikeroute.MainActivity",
    A + "screenOrientation": "sensorLandscape",
    A + "configChanges": "orientation|screenSize",
    A + "exported": "true",
})
filt = ET.SubElement(bike, "intent-filter")
ET.SubElement(filt, "action", {A + "name": "android.intent.action.MAIN"})
ET.SubElement(filt, "category", {A + "name": "android.intent.category.LAUNCHER"})

service = ET.SubElement(app, "service", {
    A + "name": "com.emperorunknown.bikeroute.MediaAccessService",
    A + "label": "BikeRoute media and notification access",
    A + "permission": "android.permission.BIND_NOTIFICATION_LISTENER_SERVICE",
    A + "exported": "true",
})
sf = ET.SubElement(service, "intent-filter")
ET.SubElement(sf, "action", {A + "name": "android.service.notification.NotificationListenerService"})

ET.indent(tree, space="    ")
tree.write(path, encoding="utf-8", xml_declaration=True)
PY

python3 - "$HEADUNIT_ROOT/app/build.gradle.kts" <<'PY'
import sys
p = sys.argv[1]
s = open(p, encoding="utf-8").read()
old_id = 'applicationId = "com.andrerinas.headunitrevived"'
new_id = 'applicationId = "com.emperorunknown.bikeroute"'
if old_id not in s and new_id not in s:
    raise SystemExit("Could not find the expected Open Headunit applicationId")
s = s.replace(old_id, new_id)
if new_id not in s:
    raise SystemExit("BikeRoute applicationId was not applied")
needle = '    implementation("org.bouncycastle:bcprov-jdk18on:1.79")'
if needle not in s:
    raise SystemExit("Could not find Open Headunit dependency insertion point")
s = s.replace(needle, '    implementation("org.maplibre.gl:android-sdk:11.11.0")\n' + needle)
# MapLibre 11.x requires API 21. Android 8.1 on the J7 Prime is API 27,
# so raising the receiver's minimum to 21 retains the target device.
import re
s, count = re.subn(r'minSdk\\s*=\\s*16', 'minSdk = 21', s, count=1)
if count == 0:
    s, count = re.subn(r'minSdkVersion\\s*\\(?\\s*16\\)?', 'minSdkVersion(21)', s, count=1)
if count == 0 and 'minSdk = 21' not in s and 'minSdkVersion(21)' not in s:
    raise SystemExit("Could not locate receiver minSdk 16 declaration")
open(p, "w", encoding="utf-8").write(s)
PY

echo "Integrated BikeRoute dashboard sources with pinned Open Headunit receiver."
