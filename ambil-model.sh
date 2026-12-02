#!/usr/bin/env bash
# Untuk build dalam Android Studio: letak model Vosk dalam assets
set -e
cd "$(dirname "$0")"
curl -L -o model.zip https://alphacephei.com/vosk/models/vosk-model-small-en-us-0.15.zip
unzip -q -o model.zip
rm -rf app/src/main/assets/model
mkdir -p app/src/main/assets
mv vosk-model-small-en-us-0.15 app/src/main/assets/model
rm model.zip
echo "Siap: app/src/main/assets/model"
