#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."

: "${CREW_ADMIN_EMAIL:?defina CREW_ADMIN_EMAIL com o e-mail do primeiro acesso}"
: "${CREW_ADMIN_PASSWORD:?defina CREW_ADMIN_PASSWORD com a senha do primeiro acesso}"

export PORT="${PORT:-8090}"
export CREW_DB_URL="${CREW_DB_URL:-jdbc:postgresql://localhost:5432/startup_crew}"
export CREW_DB_USER="${CREW_DB_USER:-postgres}"
export CREW_DB_PASSWORD="${CREW_DB_PASSWORD:-}"
export CREW_LLM_PROVIDER="${CREW_LLM_PROVIDER:-simulated}"

./mvnw -B -q package -DskipTests

jars=(crew-web/target/crew-web-*.jar)
echo "Startup Crew em http://localhost:$PORT (modelo: $CREW_LLM_PROVIDER)"
exec java -jar "${jars[0]}"
