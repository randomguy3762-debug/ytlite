@echo off
cd /d "%~dp0"
start "" "%~dp0jre\bin\javaw.exe" -Xmx256m -jar "%~dp0ytlite.jar"
