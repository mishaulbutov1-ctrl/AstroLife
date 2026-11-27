@echo off
cd /d "%~dp0"
if exist gradlew.bat (
  call gradlew.bat :app:assembleDebug
) else (
  call gradle :app:assembleDebug
)
if errorlevel 1 exit /b 1
echo APK: app\build\outputs\apk\debug\app-debug.apk
