@echo off
setlocal
rem Runs the tests on Windows. Never touches real data (the tests use temporary folders).
title DayWork testen
set "BASIS=%~dp0"
set "JAVA_HOME=%BASIS%werkzeuge\jdk"
set "PATH=%JAVA_HOME%\bin;%SystemRoot%\System32;%SystemRoot%"
set "GRADLE_USER_HOME=%LOCALAPPDATA%\DayWork-Bau\gradle"
set "LOG=%BASIS%test.log"
if not exist "%JAVA_HOME%\bin\java.exe" goto fehlt
if not exist "%BASIS%quelle\gradlew.bat" goto fehlt
echo Die Tests laufen. Das dauert einige Minuten ...
pushd "%BASIS%quelle"
call gradlew.bat --no-daemon --console=plain --continue "-Dorg.gradle.java.installations.paths=%JAVA_HOME%" :core:jvmTest :app:jvmTest > "%LOG%" 2>&1
set "ERG=%ERRORLEVEL%"
popd
echo.
if "%ERG%"=="0" (echo Alle Tests bestanden.) else (echo Es gibt Fehler. Claude wertet test.log unter Linux aus.)
pause
exit /b %ERG%
:fehlt
echo Es fehlt etwas. Unter Linux packaging/windows/bereitstellen.sh ausfuehren.
pause
exit /b 1
