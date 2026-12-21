#!/usr/bin/env bash
set -euo pipefail

DEPLOY_DIR="/data/dapnaecal"
INC_FILE="/data/infra/nginx/conf.d/dapnaecal-web-url.inc"
COMPOSE="docker compose -f ${DEPLOY_DIR}/docker-compose.app.yml"

CURRENT=$(grep -oE 'dapnaecal-web-(blue|green)' "${INC_FILE}" || echo "dapnaecal-web-blue")
if [ "${CURRENT}" = "dapnaecal-web-blue" ]; then
  TARGET="dapnaecal-web-green"
else
  TARGET="dapnaecal-web-blue"
fi

echo "[WEB Blue-Green] Current: ${CURRENT} -> Target: ${TARGET}"

${COMPOSE} pull "${TARGET}"
${COMPOSE} up -d --no-deps --force-recreate "${TARGET}"

echo "[WEB Blue-Green] Waiting for ${TARGET} health check..."
for i in $(seq 1 15); do
  if docker exec "${TARGET}" wget -qO- http://127.0.0.1:80/health | grep -q "OK"; then
    echo "[WEB Blue-Green] ${TARGET} is UP!"
    break
  fi
  if [ "$i" -eq 15 ]; then
    echo "[WEB Blue-Green] Health check failed! Keeping ${CURRENT}."
    exit 1
  fi
  sleep 1
done

echo "set \$dapnaecal_web_url ${TARGET};" > "${INC_FILE}"
docker exec infra-nginx nginx -t
docker exec infra-nginx nginx -s reload

echo "[WEB Blue-Green] Traffic switched to ${TARGET}. Stopping ${CURRENT}..."
${COMPOSE} stop "${CURRENT}" || true
docker image prune -f >/dev/null 2>&1 || true
echo "[WEB Blue-Green] Done!"
