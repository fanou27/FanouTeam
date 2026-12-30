#!/bin/bash
# Compile FanouTeam et l'ajoute au menu Programmation (compte courant, sans sudo).
set -eu
cd "$(dirname "$(readlink -f "$0")")"
command -v mvn >/dev/null || { echo "Maven est introuvable : sudo apt install maven"; exit 1; }
V=$(java -version 2>&1 | grep -oE 'version "[0-9]+' | grep -oE '[0-9]+' | head -1)
[ "${V:-0}" -ge 21 ] || { echo "Il faut Java 21 ou plus (trouvé : ${V:-aucun})."; exit 1; }
mvn -q -DskipTests clean package

APP="${HOME:?}/.local/share/fanouteam"
MENU="${HOME:?}/.local/share/applications"
mkdir -p "$APP" "$MENU"
rm -rf "${APP:?}/lib"
cp -r target/lib "$APP/lib"
cp target/fanouteam-1.0.0.jar "$APP/fanouteam.jar"
cp icone.png "$APP/icone.png"
cat > "$MENU/fanouteam.desktop" <<FIN
[Desktop Entry]
Type=Application
Name=FanouTeam
Comment=Projets en équipe sur GitHub
Exec="$(command -v java)" --enable-native-access=ALL-UNNAMED -jar "$APP/fanouteam.jar"
Icon=$APP/icone.png
Categories=Development;
Terminal=false
FIN
echo "FanouTeam est installé : menu Programmation."
