#!/usr/bin/env bash
set -euo pipefail

DEPLOY_DIR="/data/dapnaecal"
INC_FILE="/data/infra/nginx/conf.d/dapnaecal-api-url.inc"
COMPOSE="docker compose -f ${DEPLOY_DIR}/docker-compose.app.yml"

CURRENT=$(grep -oE 'dapnaecal-api-(blue|green)' "${INC_FILE}" || echo "dapnaecal-api-blue")
if [ "${CURRENT}" = "dapnaecal-api-blue" ]; then
  TARGET="dapnaecal-api-green"
else
  TARGET="dapnaecal-api-blue"
fi

echo "[API Blue-Green] Current: ${CURRENT} -> Target: ${TARGET}"

${COMPOSE} pull "${TARGET}"
${COMPOSE} up -d --no-deps --force-recreate "${TARGET}"

echo "[API Blue-Green] Waiting for ${TARGET} health check..."
for i in $(seq 1 30); do
  if docker exec "${TARGET}" curl -fsS http://localhost:8080/actuator/health | grep -q '"UP"'; then
    echo "[API Blue-Green] ${TARGET} is UP!"
    break
  fi
  if [ "$i" -eq 30 ]; then
    echo "[API Blue-Green] Health check failed! Keeping ${CURRENT}."
    docker logs --tail 40 "${TARGET}"
    exit 1
  fi
  sleep 2
done

echo "set \$dapnaecal_api_url ${TARGET};" > "${INC_FILE}"
docker exec infra-nginx nginx -t
docker exec infra-nginx nginx -s reload

echo "[API Blue-Green] Traffic switched to ${TARGET}. Stopping ${CURRENT}..."
${COMPOSE} stop "${CURRENT}" || true
docker image prune -f >/dev/null 2>&1 || true
echo "[API Blue-Green] Done!"
