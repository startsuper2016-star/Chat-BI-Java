#!/bin/bash
# chatBI shutdown script

APP_NAME=ChatBI

PIDS=$(ps -ef | grep java | grep "$APP_NAME" | grep -v grep | awk '{print $2}')

if [ -z "$PIDS" ]; then
    echo "$APP_NAME is not running"
    exit 0
fi

echo "Stopping $APP_NAME (PID: $PIDS) ..."
kill $PIDS 2>/dev/null
sleep 3

# Force kill remaining processes
for PID in $PIDS; do
    if kill -0 "$PID" 2>/dev/null; then
        echo "Force killing PID $PID ..."
        kill -9 "$PID" 2>/dev/null
    fi
done

echo "$APP_NAME stopped"