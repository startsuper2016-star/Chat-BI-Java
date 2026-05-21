@echo off
setlocal
set APP_NAME=ChatBI
set JAR_NAME=ChatBI.jar

set "BIN_DIR=%~dp0"
for %%I in ("%BIN_DIR%..") do set "DEPLOY_DIR=%%~fI"
set "LIB_DIR=%DEPLOY_DIR%\lib"
set "CONF_DIR=%DEPLOY_DIR%\conf"
set "LOG_DIR=%DEPLOY_DIR%\logs"
set "JAR_PATH=%LIB_DIR%\%JAR_NAME%"

if not exist "%JAR_PATH%" (
    echo ERROR: %JAR_PATH% not found
    echo.
    echo Expected structure:
    echo   %DEPLOY_DIR%
    echo   +- lib\ChatBI.jar
    echo   +- bin\startup.bat
    echo   +- conf\
    echo   +- logs\
    pause
    exit /b 1
)
if not exist "%LOG_DIR%" mkdir "%LOG_DIR%"

echo ========================================
echo Starting %APP_NAME%...
echo ========================================
echo JAR:  %JAR_PATH%
echo Conf: %CONF_DIR%
echo Logs: %LOG_DIR%
echo.

start "%APP_NAME%" java -Xms512m -Xmx1024m -Dfile.encoding=UTF-8 -jar "%JAR_PATH%" --spring.config.additional-location="file:%CONF_DIR%/" >> "%LOG_DIR%\console.log" 2>&1

echo PID is shown in the new console window.
echo Log file: %LOG_DIR%\console.log
echo.
pause