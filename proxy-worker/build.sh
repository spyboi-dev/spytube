#!/bin/sh
# Builds worker.js = the site's stream-proxy function + the Worker entry. One source of truth.
set -e
cd "$(dirname "$0")"
cat ../functions/api/stream-proxy.js wrapper.js > worker.js
node --check worker.js
echo "built worker.js"
