#!/usr/bin/env bash
# Builds the F-Droid repository from the APKs in fdroid/repo/ and copies its
# public part into the folder given as the first argument (the Pages site).
#
# Needs fdroidserver, apksigner and keytool, and two environment variables:
# FDROID_REPO_KEYSTORE (the PKCS12 keystore, base64, key alias "repokey")
# and FDROID_REPO_PASSWORD.
set -euo pipefail

site=$(realpath -m "$1")
cd "$(dirname "$0")"
appid=io.github.eugeniusz_gienek.kinopilot

if [ -z "${FDROID_REPO_KEYSTORE:-}" ] || [ -z "${FDROID_REPO_PASSWORD:-}" ]; then
  echo "FDROID_REPO_KEYSTORE and FDROID_REPO_PASSWORD have to be set" >&2
  exit 1
fi
if ! ls repo/*.apk >/dev/null 2>&1; then
  echo "No APKs in fdroid/repo/" >&2
  exit 1
fi

trap 'rm -f keystore.p12' EXIT
(umask 077 && echo "$FDROID_REPO_KEYSTORE" | base64 -d > keystore.p12)
chmod 600 config.yml

# App metadata: app-metadata.yml plus one Builds entry per APK and the newest
# version. Without them F-Droid doesn't show the changelogs as "What's new".
python3 - "$appid" > app-versions.yml <<'PY'
import glob, sys
from fdroidserver import common
ids = sorted((common.get_apk_id(f) for f in glob.glob("repo/*.apk")), key=lambda i: int(i[1]))
print("Builds:")
for _, code, name in ids:
    print(f"  - versionName: '{name}'\n    versionCode: {code}\n    commit: v{name}")
_, code, name = ids[-1]
print(f"CurrentVersion: '{name}'\nCurrentVersionCode: {code}")
PY
rm -rf metadata
mkdir -p "metadata/$appid"
cat app-metadata.yml app-versions.yml > "metadata/$appid.yml"
rm app-versions.yml
# Texts, screenshots and changelogs come from the app's fastlane folder
cp -r ../fastlane/metadata/android/. "metadata/$appid/"
cp ../fastlane/metadata/android/en-US/images/icon.png icon.png

fdroid update --pretty

# What F-Droid shows as the repository's fingerprint: SHA-256 of the certificate
fingerprint=$(keytool -exportcert -alias repokey -keystore keystore.p12 -storetype PKCS12 \
  -storepass:env FDROID_REPO_PASSWORD | sha256sum | cut -d' ' -f1 | tr a-f A-F)

rm -rf "$site"
mkdir -p "$site/fdroid"
cp -r repo "$site/fdroid/repo"
rm -rf "$site/fdroid/repo/status"
touch "$site/.nojekyll"
cat > "$site/index.html" <<HTML
<!DOCTYPE html>
<html>
<head>
<meta charset="utf-8">
<meta http-equiv="refresh" content="0; url=fdroid/repo/">
<title>Kinopilot</title>
</head>
<body><a href="fdroid/repo/">Kinopilot F-Droid repository</a></body>
</html>
HTML

chmod -R a+rX "$site"

echo "Repository fingerprint: $fingerprint"
if [ -n "${GITHUB_OUTPUT:-}" ]; then
  echo "fingerprint=$fingerprint" >> "$GITHUB_OUTPUT"
fi
