#!/bin/sh
# Usage: CLOUDFLARE_API_TOKEN=... CLOUDFLARE_ACCOUNT_ID=... ./deploy.sh [worker-name]
# Deploys the proxy to one Cloudflare account on workers.dev (free plan).
set -e
cd "$(dirname "$0")"
./build.sh
NAME="${1:-spytube-proxy}"
npx -y wrangler@4 deploy --name "$NAME"
