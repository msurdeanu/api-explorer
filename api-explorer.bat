@echo off
cd /d "%~dp0target"
"%USERPROFILE%\.jdks\temurin-25.0.5.1\bin\java.exe" -Xmx4g -XX:+UseCompactObjectHeaders -jar api-explorer.jar
pause
