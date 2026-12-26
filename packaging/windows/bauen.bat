@echo off
setlocal
rem Builds the portable DayWork for Windows. Needs no installation and no admin rights.
rem The first run downloads Gradle and the libraries (internet needed, about 10 minutes).
title DayWork bauen
set "BASIS=%~dp0"
set "JAVA_HOME=%BASIS%werkzeuge\jdk"
set "PATH=%JAVA_HOME%\bin;%SystemRoot%\System32;%SystemRoot%"
set "GRADLE_USER_HOME=%LOCALAPPDATA%\DayWork-Bau\gradle"
set "LOG=%BASIS%bau.log"
if not exist "%JAVA_HOME%\bin\java.exe" (
  echo Das Verzeichnis werkzeuge\jdk fehlt. Unter Linux packaging/windows/bereitstellen.sh ausfuehren.
  goto fehler
)
if not exist "%BASIS%quelle\gradlew.bat" (
  echo Das Verzeichnis quelle fehlt. Unter Linux packaging/windows/bereitstellen.sh ausfuehren.
  goto fehler
)
echo DayWork wird gebaut. Das dauert einige Minuten, beim ersten Mal laenger ...
echo Protokoll: %LOG%
pushd "%BASIS%quelle"
if exist "app\build\portable" rmdir /s /q "app\build\portable"
call gradlew.bat --no-daemon --console=plain "-Dorg.gradle.java.installations.paths=%JAVA_HOME%" :app:packagePortableZip > "%LOG%" 2>&1
set "ERG=%ERRORLEVEL%"
if "%ERG%"=="0" goto gebaut
rem Second attempt with a detailed log (bau-info.log), e.g. after a dropped Gradle daemon connection.
echo.
echo Der erste Versuch ist fehlgeschlagen (siehe bau.log). Zweiter Versuch mit ausfuehrlichem Protokoll ...
echo Protokoll: %BASIS%bau-info.log
call gradlew.bat --no-daemon --console=plain --info "-Dorg.gradle.java.installations.paths=%JAVA_HOME%" :app:packagePortableZip > "%BASIS%bau-info.log" 2>&1
set "ERG=%ERRORLEVEL%"
:gebaut
popd
if not "%ERG%"=="0" (
  echo.
  echo Der Bau ist auch im zweiten Versuch fehlgeschlagen. Bitte bau.log und bau-info.log an Claude geben.
  goto fehler
)
if not exist "%BASIS%fertig" mkdir "%BASIS%fertig"
copy /y "%BASIS%quelle\app\build\portable\DayWork-*-windows.zip" "%BASIS%fertig\" >nul
if errorlevel 1 (
  echo Das fertige ZIP wurde nicht gefunden. Bitte bau.log pruefen.
  goto fehler
)
echo.
echo Fertig. Das ZIP liegt in %BASIS%fertig
dir /b "%BASIS%fertig"
if not "%1"=="/still" pause
exit /b 0
:fehler
echo.
if not "%1"=="/still" pause
exit /b 1
