@echo off
rem Double-click to start the OpenHypixel server (no Git Bash/WSL needed).
rem Builds the plugin when needed, installs it and the maps into run\, then runs Paper 1.8.8 on Java 8.
setlocal EnableExtensions
cd /d "%~dp0"

rem Reuse build/libs/OpenHypixel.jar when it is newer than every source/build file.
set "NEED_BUILD="
if not exist "build\libs\OpenHypixel.jar" set "NEED_BUILD=1"
if not defined NEED_BUILD (
  for /f %%T in ('powershell -NoProfile -Command "$j=(Get-Item 'build\libs\OpenHypixel.jar').LastWriteTimeUtc; $n=@(Get-ChildItem 'src\main','build.gradle','settings.gradle' -Recurse -File -ErrorAction SilentlyContinue ^| Where-Object {$_.LastWriteTimeUtc -gt $j}); if($n.Count -gt 0){'1'}else{'0'}"') do set "NEED_BUILD=%%T"
)
if "%NEED_BUILD%"=="1" (
  call :build
  if errorlevel 1 (
    pause
    exit /b 1
  )
) else (
  echo Reusing existing build/libs/OpenHypixel.jar ^(up to date^).
)

if not exist "run\plugins\OpenHypixel\maps" mkdir "run\plugins\OpenHypixel\maps"
copy /y "build\libs\OpenHypixel.jar" "run\plugins\OpenHypixel.jar" >nul

rem Pick the Paper 1.8.8 server jar (fall back to spigot-1.8.8.jar).
set "SERVER_JAR="
if exist "run\paper-1.8.8-445.jar" set "SERVER_JAR=paper-1.8.8-445.jar"
if not defined SERVER_JAR if exist "run\spigot-1.8.8.jar" set "SERVER_JAR=spigot-1.8.8.jar"
if not defined SERVER_JAR (
  for /f "delims=" %%J in ('dir /s /b "%USERPROFILE%\.gradle\caches\modules-2\files-2.1\org.spigotmc\spigot\spigot-1.8.8-R0.1-SNAPSHOT.jar" 2^>nul') do copy /y "%%J" "run\spigot-1.8.8.jar" >nul
)
if not exist "run\paper-1.8.8-445.jar" if not exist "run\spigot-1.8.8.jar" (
  echo Server jar not found. Put paper-1.8.8-445.jar ^(or spigot-1.8.8.jar^) into the run\ folder.
  pause
  exit /b 1
)
if not defined SERVER_JAR set "SERVER_JAR=spigot-1.8.8.jar"

rem Install the bundled maps (maps\) and any you imported yourself (import\ready\) that aren't in run\ yet.
for /d %%M in ("maps\*" "import\ready\*") do (
  if not exist "run\plugins\OpenHypixel\maps\%%~nxM" xcopy /e /i /q "%%M" "run\plugins\OpenHypixel\maps\%%~nxM" >nul
)

rem First start: default server settings (offline mode, RCON with a random password, allow-flight for the anticheat modes).
if not exist "run\server.properties" (
  if exist "server-defaults\server.properties" (
    powershell -NoProfile -Command "$p=-join((48..57)+(97..122)|Get-Random -Count 20|%%{[char]$_}); (Get-Content 'server-defaults\server.properties') -replace 'CHANGE_ME',$p | Set-Content -Encoding ascii 'run\server.properties'"
  ) else (
    echo server-defaults\server.properties is missing.
    pause
    exit /b 1
  )
)
if not exist "run\spigot.yml" if exist "server-defaults\spigot.yml" copy /y "server-defaults\spigot.yml" "run\spigot.yml" >nul

findstr /c:"eula=true" "run\eula.txt" >nul 2>&1
if errorlevel 1 (
  echo Minecraft servers need you to accept the Minecraft EULA: https://aka.ms/MinecraftEULA
  set /p "EULA=Do you accept it? (y/n) "
  call :accept_eula
  if errorlevel 1 exit /b 1
)

rem OpenHypixel is the only plugin installed and runs on Java 8, the native runtime of Paper 1.8.8.
rem Look for a Java 8 runtime: OPENHYPIXEL_JAVA, .tools\jdk*, common install folders, JAVA_HOME, PATH.
set "JAVA_EXE="
if defined OPENHYPIXEL_JAVA call :try_java "%OPENHYPIXEL_JAVA%"
if not defined JAVA_EXE for /d %%D in (".tools\jdk*") do if not defined JAVA_EXE call :try_java "%%~fD\bin\java.exe"
if not defined JAVA_EXE for /d %%D in ("%ProgramFiles%\Zulu\zulu-8*" "%ProgramFiles%\Eclipse Adoptium\jdk8*" "%ProgramFiles%\AdoptOpenJDK\jdk8*" "%ProgramFiles%\Java\jdk1.8*" "%ProgramFiles%\BellSoft\LibericaJDK-8*" "%ProgramFiles%\Microsoft\jdk-8*" "%USERPROFILE%\.jdks\*8*") do if not defined JAVA_EXE call :try_java "%%~fD\bin\java.exe"
if not defined JAVA_EXE if defined JAVA_HOME call :try_java "%JAVA_HOME%\bin\java.exe"
if not defined JAVA_EXE for /f "delims=" %%J in ('where java 2^>nul') do if not defined JAVA_EXE call :try_java "%%~fJ"
if not defined JAVA_EXE (
  echo Java 8 was not found.
  echo OpenHypixel and Paper 1.8.8 run on Java 8. Install a Java 8 JDK ^(https://adoptium.net^),
  echo put it under .tools\jdk8, or set OPENHYPIXEL_JAVA to the full path of a Java 8 java.exe.
  pause
  exit /b 1
)

cd run
echo Starting Paper 1.8.8 with Java 8 ^(OpenHypixel is the only installed plugin^). Join "localhost" and type "stop" here to shut down.
"%JAVA_EXE%" -Xms2G -Xmx4G -XX:+UseG1GC %OPENHYPIXEL_JVM_OPTS% -jar %SERVER_JAR% nogui
pause
exit /b 0

:build
echo Building plugin...
set "GRADLE_CMD="
where gradle >nul 2>&1 && set "GRADLE_CMD=gradle"
if not defined GRADLE_CMD if exist "gradlew.bat" set "GRADLE_CMD=gradlew.bat"
if not defined GRADLE_CMD (
  echo Gradle was not found. Install Gradle 9+ or run gradlew.bat with a JDK 17+.
  exit /b 1
)
call %GRADLE_CMD% build --no-daemon -q
if errorlevel 1 (
  echo Build failed. Make sure Gradle 9+ and a JDK 17+ are installed ^(java -version^).
  exit /b 1
)
exit /b 0

:try_java
if defined JAVA_EXE exit /b 0
if "%~1"=="" exit /b 0
if not exist "%~1" exit /b 0
set "JV="
"%~1" -version > "%TEMP%\openhypixel_java_ver.txt" 2>&1
for /f "tokens=3" %%V in ('findstr /i "version" "%TEMP%\openhypixel_java_ver.txt"') do if not defined JV set "JV=%%~V"
del "%TEMP%\openhypixel_java_ver.txt" >nul 2>&1
if not defined JV exit /b 0
set "JMAJ="
for /f "tokens=1 delims=._-" %%M in ("%JV%") do set "JMAJ=%%M"
if "%JMAJ%"=="1" for /f "tokens=2 delims=._-" %%M in ("%JV%") do set "JMAJ=%%M"
if not defined JMAJ exit /b 0
set "JMAJ_BAD="
for /f "delims=0123456789" %%X in ("%JMAJ%") do set "JMAJ_BAD=1"
if defined JMAJ_BAD exit /b 0
if "%JMAJ%"=="8" set "JAVA_EXE=%~1"
exit /b 0

:accept_eula
if /i "%EULA%"=="y" (
  > "run\eula.txt" echo eula=true
  exit /b 0
)
echo The server can't start without accepting the EULA.
exit /b 1
