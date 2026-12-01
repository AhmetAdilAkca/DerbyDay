@echo off
rem =====================================================================
rem DerbyDay uygulamasini baslatir:  cift tiklayin ya da cmd'de calistir.bat
rem Gerekli: Java 17+ ve calisan PostgreSQL (derbyday veritabani kurulmus olmali).
rem Maven yoksa ilk calistirmada Maven 3.9.9 bir kez indirilir (~10 MB).
rem Tarayicida: http://localhost:8080
rem =====================================================================
setlocal
cd /d "%~dp0"

where mvn >nul 2>nul
if %errorlevel%==0 (
    set "MVN=mvn"
    goto calistir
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

:calistir
echo.
echo DerbyDay baslatiliyor (ilk calistirmada bagimliliklar indirilir, birkac dakika surebilir)...
echo Hazir oldugunda tarayicida acin:  http://localhost:8080
echo Durdurmak icin bu pencerede Ctrl+C.
echo.
call "%MVN%" -q spring-boot:run
pause
