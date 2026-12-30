@echo off
rem Lance FanouTeam (compile la premiere fois).
cd /d "%~dp0"
if not exist target\fanouteam-1.0.0.jar call mvn -q -DskipTests package
if errorlevel 1 (pause & exit /b 1)
start "" javaw --enable-native-access=ALL-UNNAMED -jar target\fanouteam-1.0.0.jar
