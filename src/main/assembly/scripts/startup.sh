#!/bin/bash
# chatBI startup script

APP_NAME=ChatBI
JAR_NAME=ChatBI.jar

BIN_DIR=$(cd "$(dirname "$0")" && pwd)
DEPLOY_DIR=$(dirname "$BIN_DIR")

LIB_DIR=$DEPLOY_DIR/lib
CONF_DIR=$DEPLOY_DIR/conf
LOG_DIR=$DEPLOY_DIR/logs
JAR_PATH=$LIB_DIR/$JAR_NAME

if [ ! -f "$JAR_PATH" ]; then
    echo "ERROR: $JAR_PATH not found"
    exit 1
fi

mkdir -p "$LOG_DIR"

JAVA_OPTS="-Xms512m -Xmx1024m -Dfile.encoding=UTF-8"

echo "========================================"
echo " Starting $APP_NAME..."
echo "========================================"
echo "JAR:  $JAR_PATH"
echo "Conf: $CONF_DIR"
echo "Logs: $LOG_DIR"
echo.

nohup java -jar $JAVA_OPTS "$JAR_PATH" \
    --spring.config.additional-location="file:$CONF_DIR/" \
    > "$LOG_DIR/console.log" 2>&1 &

PID=$!
echo "PID: $PID"
echo "Log: $LOG_DIR/console.log"