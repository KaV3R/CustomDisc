@echo off
setlocal enabledelayedexpansion

set "JDK=C:\Program Files\Java\jdk-26.0.2"
set "SERVER=F:\mc_server"
set "API=%SERVER%\bundler\libraries\bukkit-26.1.2-R0.1-SNAPSHOT.jar"
set "ROOT=%~dp0"
set "OUT=%ROOT%build\classes"

if not exist "%API%" (
  echo [HIBA] Nem talalom a Bukkit API jart: %API%
  exit /b 1
)

if exist "%ROOT%build" rmdir /s /q "%ROOT%build"
mkdir "%OUT%"

dir /s /b "%ROOT%src\main\java\*.java" > "%ROOT%build\sources.txt"
"%JDK%\bin\javac.exe" -encoding UTF-8 --release 21 -Xlint:all -cp "%API%" -d "%OUT%" "@%ROOT%build\sources.txt"
if errorlevel 1 (
  echo [HIBA] Forditasi hiba.
  exit /b 1
)

xcopy /e /i /y /q "%ROOT%src\main\resources\*" "%OUT%\" >nul
"%JDK%\bin\jar.exe" --create --file "%ROOT%build\CustomDiscs.jar" -C "%OUT%" .
if errorlevel 1 exit /b 1

echo.
echo [OK] Elkeszult: %ROOT%build\CustomDiscs.jar
echo      Telepites:  copy /y "%ROOT%build\CustomDiscs.jar" "%SERVER%\plugins\"
