#!/usr/bin/env bash
# Compile l'appli et la lampe, puis publie une version sur GitHub. Usage : bash publier.sh [--compiler]
# Avant : augmenter VERSION (lampe_carte.ino), versionCode et versionName (appli/app/build.gradle).
set -euo pipefail
cd "$(dirname "$0")"
code=$(grep -oP 'versionCode \K\d+' appli/app/build.gradle)
nom=$(grep -oP 'versionName "\K[^"]+' appli/app/build.gradle)
lampe=$(grep -oP 'constexpr int VERSION = \K\d+' lampe_carte/lampe_carte.ino)
[ "$code" = "$lampe" ] || { echo "Versions différentes : appli $code, lampe $lampe"; exit 1; }

O="${ESP32_OUTILS:-$HOME/esp32-outils}"
G=$(ls -d "$HOME"/.gradle/wrapper/dists/gradle-8.14.3-all/*/gradle-8.14.3 | head -1)
rm -rf sortie; mkdir sortie
"$O/cli/arduino-cli.exe" --config-file "$O/arduino-cli.yaml" compile -j 0 \
  --fqbn "esp32:esp32:esp32c3:CDCOnBoot=cdc,PartitionScheme=min_spiffs" --build-path "$O/build-c3" lampe_carte > sortie/lampe.log 2>&1 & l=$!
(cd appli && "$G/bin/gradle" -q assembleRelease lintRelease) & a=$!
wait $l || { tail -20 sortie/lampe.log; exit 1; }
wait $a
grep octets sortie/lampe.log
cp "$O/build-c3/lampe_carte.ino.bin" sortie/lampe.bin
cp appli/app/build/outputs/apk/release/app-release.apk sortie/Lampe.apk
printf '{"version":%s,"nom":"%s"}\n' "$code" "$nom" > sortie/version.json
cp sortie/Lampe.apk Lampe.apk
[ "${1:-}" = --compiler ] && exit 0

[ -z "$(git status --porcelain)" ] || { echo "Des changements ne sont pas enregistrés dans git"; exit 1; }
git push
gh release create "v$nom" sortie/Lampe.apk sortie/lampe.bin sortie/version.json --title "Version $nom" --generate-notes
