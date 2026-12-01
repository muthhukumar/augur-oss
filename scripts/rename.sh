#!/usr/bin/env bash
# Rename the template to a real app: package id, display name, root project name.
# Usage: ./scripts/rename.sh <applicationId> "<App Name>"
#   e.g. ./scripts/rename.sh com.muthukumar.sweepr "Sweepr"
set -euo pipefail

OLD_ID="com.example.app"
NEW_ID="${1:-}"
NEW_NAME="${2:-}"

if [ -z "$NEW_ID" ] || [ -z "$NEW_NAME" ]; then
  echo "usage: $0 <applicationId> \"<App Name>\"   e.g. $0 com.muthukumar.sweepr \"Sweepr\"" >&2
  exit 1
fi

if ! printf '%s' "$NEW_ID" | grep -Eq '^[a-z][a-z0-9_]*(\.[a-z][a-z0-9_]*)+$'; then
  echo "applicationId must look like com.example.app (lowercase, dots, at least two parts)" >&2
  exit 1
fi

# Kotlin/Java keywords break the package line and R-class generation.
KEYWORDS=" as break class continue do else false for fun if in interface is null object package return super this throw true try typealias typeof val var when while abstract assert boolean byte case catch char const default double enum extends final finally float goto implements import instanceof int long native new private protected public short static strictfp switch synchronized throws transient void volatile "
IFS=. read -r -a SEGMENTS <<< "$NEW_ID"
for seg in "${SEGMENTS[@]}"; do
  case "$KEYWORDS" in *" $seg "*)
    echo "applicationId segment '$seg' is a Kotlin/Java keyword; pick another" >&2
    exit 1;;
  esac
done

if printf '%s' "$NEW_NAME" | grep -q '["\\]'; then
  echo "App name must not contain double quotes or backslashes" >&2
  exit 1
fi

cd "$(dirname "$0")/.."

OLD_PATH="${OLD_ID//.//}"
NEW_PATH="${NEW_ID//.//}"

if [ -d "app/src/main/kotlin/$OLD_PATH" ]; then
  stash="$(mktemp -d)"
  cp -R "app/src/main/kotlin/$OLD_PATH/." "$stash/"
  rm -rf "app/src/main/kotlin/$OLD_PATH"
  mkdir -p "app/src/main/kotlin/$NEW_PATH"
  cp -R "$stash/." "app/src/main/kotlin/$NEW_PATH/"
  rm -rf "$stash"

  # Remove the now-empty old package parents (com/example), stopping before kotlin/.
  old_parent="$(dirname "app/src/main/kotlin/$OLD_PATH")"
  while [ "$old_parent" != "app/src/main/kotlin" ] && [ -d "$old_parent" ] && [ -z "$(ls -A "$old_parent")" ]; do
    rmdir "$old_parent"
    old_parent="$(dirname "$old_parent")"
  done
fi

# Replace the package id in Gradle files, the manifest and every Kotlin file.
# Leave scripts/ and README.md alone: they document the template's own id.
while IFS= read -r file; do
  sed -i '' "s|${OLD_ID//./\\.}|${NEW_ID}|g" "$file"
done < <(grep -rl "$OLD_ID" . --exclude-dir=build --exclude-dir=.git --exclude-dir=.gradle \
  --exclude-dir=.kotlin --exclude-dir=scripts --exclude=README.md)

# The name goes into XML and a Kotlin string, so set it with Python (no sed/XML escaping traps).
python3 - "$NEW_NAME" <<'PY'
import re, sys
from xml.sax.saxutils import escape
name = sys.argv[1]
p = "app/src/main/res/values/strings.xml"
t = open(p).read()
# Android string resources also treat ' and @/? at the start specially.
xml_name = escape(name).replace("'", "\\'")
if xml_name[:1] in "@?":
    xml_name = "\\" + xml_name
t = re.sub(r'<string name="app_name">.*?</string>',
           lambda m: f'<string name="app_name">{xml_name}</string>', t)
open(p, "w").write(t)
p = "settings.gradle.kts"
t = open(p).read()
# Gradle forbids / \ : < > " ? * | in project names; the display name above keeps them.
project = re.sub(r'\s+', ' ', re.sub(r'[/\\:<>"?*|$]', '', name)).strip() or "app"
t = re.sub(r'rootProject\.name = ".*"', lambda m: f'rootProject.name = "{project}"', t)
open(p, "w").write(t)
PY

echo "Renamed to ${NEW_ID} (${NEW_NAME})."
echo "Next: ./scripts/make-keystore.sh <short-name>, then make install"
