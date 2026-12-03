@echo off
rem =====================================================================
rem DerbyDay uygulamasini baslatir:  cift tiklayin ya da cmd'de calistir.bat
rem Gerekli: Java 17+ ve calisan PostgreSQL (derbyday veritabani kurulmus olmali).
rem Maven yoksa ilk calistirmada Maven 3.9.9 bir kez indirilir (~10 MB).
rem Tarayicida: http://localhost:8080
rem Ayar vermek icin: calistir.bat --derbyday.zamanlayici.transfer-kilidi=true
rem =====================================================================
setlocal
cd /d "%~dp0"

rem Maven JAVA_HOME tanimliysa onu, degilse PATH'teki java'yi kullanir; ayni Java'nin surumu denetlenir.
set "JAVA_EXE=java"
if defined JAVA_HOME if exist "%JAVA_HOME%\bin\java.exe" set "JAVA_EXE=%JAVA_HOME%\bin\java.exe"
call "%JAVA_EXE%" -version >nul 2>nul
if errorlevel 1 (
    echo Java bulunamadi. Java 17 ya da ustu bir JDK kurun ^(ornegin Eclipse Temurin 21^) ve tekrar deneyin.
    pause
    exit /b 1
)
set "JSURUM="
for /f "tokens=3" %%v in ('call "%JAVA_EXE%" -version 2^>^&1 ^| findstr /i /c:"version"') do if not defined JSURUM set "JSURUM=%%~v"
set "JANA=17"
for /f "delims=." %%m in ("%JSURUM%") do set "JANA=%%m"
if "%JANA%"=="1" set "JANA=8"
if %JANA% LSS 17 (
    echo Java %JSURUM% bulundu; Java 17 ya da ustu bir JDK gerekli ^(ornegin Eclipse Temurin 21^).
    echo Kullanilan: %JAVA_EXE%  ^(JAVA_HOME tanimliysa Maven onu kullanir^)
    pause
    exit /b 1
)

where mvn >nul 2>nul
if %errorlevel%==0 (
    set "MVN=mvn"
    goto maven_hazir
)

set "MVN_SURUM=3.9.9"
set "MVN_KLASOR=%USERPROFILE%\.m2\wrapper\apache-maven-%MVN_SURUM%"
if not exist "%MVN_KLASOR%\bin\mvn.cmd" (
    echo Maven %MVN_SURUM% indiriliyor...
    powershell -NoProfile -ExecutionPolicy Bypass -Command ^
        "$ErrorActionPreference='Stop';" ^
        "[Net.ServicePointManager]::SecurityProtocol=[Net.SecurityProtocolType]::Tls12;" ^
        "$zip=Join-Path $env:TEMP 'maven-%MVN_SURUM%.zip';" ^
        "Invoke-WebRequest -Uri 'https://repo.maven.apache.org/maven2/org/apache/maven/apache-maven/%MVN_SURUM%/apache-maven-%MVN_SURUM%-bin.zip' -OutFile $zip;" ^
        "New-Item -ItemType Directory -Force -Path (Join-Path $env:USERPROFILE '.m2\wrapper') | Out-Null;" ^
        "Expand-Archive -Force $zip (Join-Path $env:USERPROFILE '.m2\wrapper')"
    if errorlevel 1 (
        echo Maven indirilemedi. Internet baglantinizi kontrol edin.
        pause
        exit /b 1
    )
)
set "MVN=%MVN_KLASOR%\bin\mvn.cmd"

:maven_hazir
echo.
echo DerbyDay baslatiliyor (ilk calistirmada bagimliliklar indirilir, birkac dakika surebilir)...
echo Hazir oldugunda tarayicida acin:  http://localhost:8080
echo Durdurmak icin bu pencerede Ctrl+C.
echo.
if "%~1"=="" (
    call "%MVN%" -q spring-boot:run
) else (
    call "%MVN%" -q spring-boot:run "-Dspring-boot.run.arguments=%*"
)
pause
