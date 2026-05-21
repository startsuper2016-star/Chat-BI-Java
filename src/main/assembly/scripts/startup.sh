#!/bin/bash
# chatBI startup script — starts the application as a background daemon process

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
PID_FILE="$LOG_DIR/${APP_NAME}.pid"

# Kill existing process if already running
if [ -f "$PID_FILE" ]; then
    OLD_PID=$(cat "$PID_FILE")
    if kill -0 "$OLD_PID" 2>/dev/null; then
        echo "Stopping existing $APP_NAME (PID: $OLD_PID)..."
        kill "$OLD_PID" 2>/dev/null
        sleep 2
        # Force kill if still alive
        if kill -0 "$OLD_PID" 2>/dev/null; then
            echo "Force killing $OLD_PID..."
            kill -9 "$OLD_PID" 2>/dev/null
            sleep 1
        fi
        echo "Existing process stopped."
    fi
    rm -f "$PID_FILE"
fi

echo "========================================"
echo " Starting $APP_NAME (background daemon)..."
echo "========================================"
echo " JAR:  $JAR_PATH"
echo " Conf: $CONF_DIR"
echo " Logs: $LOG_DIR"
echo ""

nohup java -jar $JAVA_OPTS "$JAR_PATH" \
    --spring.config.additional-location="file:$CONF_DIR/" \
    > "$LOG_DIR/console.log" 2>&1 &

PID=$!
echo "$PID" > "$PID_FILE"

# Verify startup
sleep 3
if kill -0 "$PID" 2>/dev/null; then
    echo "----------------------------------------"
    echo " $APP_NAME started successfully (PID: $PID)"
    echo " Console log: $LOG_DIR/console.log"
    echo " PID file:    $PID_FILE"
    echo "----------------------------------------"
else
    echo "ERROR: $APP_NAME failed to start. Check logs:"
    echo "  tail -50 $LOG_DIR/console.log"
    rm -f "$PID_FILE"
    exit 1
fi