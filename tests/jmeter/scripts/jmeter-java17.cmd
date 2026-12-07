
@echo off
setlocal EnableExtensions

rem ==================================================
rem UPSGlam - Ejecutor Apache JMeter con Java 17 LTS
rem ==================================================

set "JAVA_HOME=C:\Program Files\Eclipse Adoptium\jdk-17.0.21.10002-hotspot"
set "JMETER_HOME=C:\JMeter\apache-jmeter-5.6.3"
set "PATH=%JAVA_HOME%\bin;%PATH%"
set "JRE_HOME="
set "JAVACMD=%JAVA_HOME%\bin\java.exe"

if not exist "%JAVA_HOME%\bin\java.exe" (
    echo [ERROR] Java 17 no encontrado.
    exit /b 1
)

if not exist "%JMETER_HOME%\bin\jmeter.bat" (
    echo [ERROR] Apache JMeter no encontrado.
    exit /b 1
)

echo ==================================================
echo UPSGlam - Apache JMeter con Java 17
echo ==================================================

"%JAVA_HOME%\bin\java.exe" -version

if errorlevel 1 (
    exit /b 1
)

call "%JMETER_HOME%\bin\jmeter.bat" %*

set "RESULT=%ERRORLEVEL%"

endlocal & exit /b %RESULT%
