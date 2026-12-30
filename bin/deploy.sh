#!/bin/bash

set -e

JENKINS_HOME=../docker/volumes/jenkins-home

PLUGIN="${1:?Usage: $0 <plugin>}"
PLUGINS="$JENKINS_HOME/plugins"

echo "Installing plugin $PLUGIN in $JENKINS_HOME"
# Do not use "$PLUGIN"*: this would also delete plugins with the same prefix, e.g., coverage-model-api
rm -rf "$PLUGINS/$PLUGIN" "$PLUGINS/$PLUGIN".*
cp -fv "plugin/target/$PLUGIN.hpi" "$PLUGINS/$PLUGIN.jpi"

CURRENT_UID="$(id -u):$(id -g)"
export CURRENT_UID
IS_RUNNING=$(docker compose ps -q jenkins)
if [[ "$IS_RUNNING" != "" ]]; then
    docker compose restart
    echo "Restarting Jenkins (docker compose with user ID ${CURRENT_UID}) ..."
fi

