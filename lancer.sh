#!/bin/bash
# Lance FanouTeam sans l'installer (compile la première fois).
cd "$(dirname "$(readlink -f "$0")")" || exit 1
JAR=target/fanouteam-1.0.0.jar
[ -f "$JAR" ] || mvn -q -DskipTests package || exit 1
exec java --enable-native-access=ALL-UNNAMED -jar "$JAR"
