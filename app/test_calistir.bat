@echo off
rem =====================================================================
rem DerbyDay uctan uca testleri (JUnit 5 + Spring Boot, gercek PostgreSQL):
rem 10 transaction'in basari ve ROLLBACK durumlari, RLS ve rol yetkileri,
rem eszamanli transfer / transfer kilidi, analitik sorgular, indeks planlari,
rem menu yetkileri. Ayrintilar: test\uctanuca\UctanUcaTest.java
rem
rem Testler derbyday veritabaninin bir KOPYASINDA (derbyday_test) calisir;
rem kopya sonunda silinir, asil veritabani degismez.
rem Gerekli: Java 17+, PostgreSQL'in bin klasoru PATH'te (psql), derbyday kurulmus.
rem Uygulama KAPALI olmali: kopya alinirken derbyday'e baska baglanti olmamali.
rem postgres kullanicisinin sifresi basta ve sonda iki kez sorulabilir; bir kez girmek icin
rem once:  set PGPASSWORD=sifreniz
rem =====================================================================
setlocal
cd /d "%~dp0"

where psql >nul 2>nul
if errorlevel 1 (
    echo psql bulunamadi: PostgreSQL'in bin klasorunu PATH'e ekleyin
    echo ^(ornegin C:\Program Files\PostgreSQL\16\bin^).
    pause
    exit /b 1
)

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
echo derbyday_test kopyasi olusturuluyor...
psql -U postgres -h localhost -d postgres -v ON_ERROR_STOP=1 -c "DROP DATABASE IF EXISTS derbyday_test" -c "CREATE DATABASE derbyday_test TEMPLATE derbyday"
if errorlevel 1 (
    echo Kopya olusturulamadi ^(yukaridaki psql mesajina bakin^). Olasi nedenler:
    echo  - derbyday'e bagli bir oturum var: uygulamayi ^(calistir.bat^) ve SQL Shell / pgAdmin'de
    echo    derbyday'e bagli pencereleri kapatin ^(ya da \c postgres yapin^);
    echo  - PostgreSQL calismiyor ya da postgres sifresi yanlis.
    pause
    exit /b 1
)
call "%MVN%" -B test
set "SONUC=%errorlevel%"
psql -U postgres -h localhost -d postgres -c "DROP DATABASE IF EXISTS derbyday_test"
echo.
if "%SONUC%"=="0" (
    echo TUM TESTLER GECTI.
) else (
    echo BAZI TESTLER BASARISIZ: ayrintilar app\target\surefire-reports klasorunde.
)
pause
exit /b %SONUC%
