#!/usr/bin/env bash
# Compile l'appli et la lampe, puis publie une version sur GitHub. Usage : bash publier.sh [--compiler]
# Avant : augmenter VERSION (lampe_carte.ino), versionCode et versionName (appli/app/build.gradle).
set -euo pipefail
base=
cd "$(dirname "$0")"
code=$(grep -oP 'versionCode \K\d+' appli/app/build.gradle)
nom=$(grep -oP 'versionName "\K[^"]+' appli/app/build.gradle)
lampe=$(grep -oP 'constexpr int VERSION = \K\d+' lampe_carte/lampe_carte.ino)
# x.y.z avec z > 0 : seul l'écran change, l'appli le remplace sans se fermer. Tout autre changement demande un nouveau numéro.
if [[ "$nom" =~ ^([0-9]+\.[0-9]+)\.[1-9][0-9]*$ ]]; then
  base="v${BASH_REMATCH[1]}"
  git fetch -q origin "refs/tags/$base:refs/tags/$base"
  git diff --quiet "$base" -- lampe_carte appli/app/src/main ':!appli/app/src/main/assets/index.html' \
    || { echo "Autre chose que l'écran a changé depuis $base : augmente versionCode et VERSION"; exit 1; }
fi
[ "$code" = "$lampe" ] || { echo "Versions différentes : appli $code, lampe $lampe"; exit 1; }

J="$(cygpath -u "$JAVA_HOME")/bin"
O="${ESP32_OUTILS:-$HOME/esp32-outils}"
G=$(ls -d "$HOME"/.gradle/wrapper/dists/gradle-8.14.3-all/*/gradle-8.14.3 | head -1)
rm -rf sortie; mkdir sortie
if [ -n "$base" ]; then
  # L'appli et la lampe de la version de base restent en ligne : si l'écran a un défaut, l'appli retombe sur le sien.
  gh release download "$base" -p Lampe.apk -p lampe.bin -D sortie
else
"$O/cli/arduino-cli.exe" --config-file "$O/arduino-cli.yaml" compile -j 0 \
  --fqbn "esp32:esp32:esp32c3:CDCOnBoot=cdc,PartitionScheme=min_spiffs" --build-path "$O/build-c3" lampe_carte > sortie/lampe.log 2>&1 & l=$!
(cd appli && "$G/bin/gradle" -q assembleRelease lintRelease) & a=$!
wait $l || { tail -20 sortie/lampe.log; exit 1; }
wait $a
grep octets sortie/lampe.log
cp "$O/build-c3/lampe_carte.ino.bin" sortie/lampe.bin
cp appli/app/build/outputs/apk/release/app-release.apk sortie/Lampe.apk
fi
printf '{"version":%s,"nom":"%s"}\n' "$code" "$nom" > sortie/version.json
cp sortie/Lampe.apk Lampe.apk
# Écran seul, signé avec la clé de l'appli
cp appli/app/src/main/assets/index.html "sortie/index-$nom.html"
"$J/jar" --create --file sortie/ecran.jar -C sortie "index-$nom.html"
"$J/jarsigner" -keystore "$HOME/.android/debug.keystore" -storepass android sortie/ecran.jar androiddebugkey > /dev/null
"$J/javac" -encoding UTF-8 -d "$O/build/essais" -cp appli/essais/faux -sourcepath appli/essais/faux appli/app/src/main/java/fr/lampe/chevet/Page.java appli/essais/EssaiPage.java
"$J/keytool" -exportcert -keystore "$HOME/.android/debug.keystore" -storepass android -alias androiddebugkey -file sortie/cle.der 2> /dev/null
"$J/java" -cp "$O/build/essais" fr.lampe.chevet.EssaiPage sortie/ecran.jar "$nom" sortie/cle.der
[ "${1:-}" = --compiler ] && exit 0

[ -z "$(git status --porcelain)" ] || { echo "Des changements ne sont pas enregistrés dans git"; exit 1; }
git push
gh release create "v$nom" sortie/Lampe.apk sortie/lampe.bin sortie/version.json sortie/ecran.jar --title "Version $nom" --generate-notes
