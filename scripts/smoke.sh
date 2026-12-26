#!/usr/bin/env bash
set -euo pipefail

: "${CREW_ADMIN_EMAIL:?defina CREW_ADMIN_EMAIL}"
: "${CREW_ADMIN_PASSWORD:?defina CREW_ADMIN_PASSWORD}"
base="${CREW_BASE_URL:-http://localhost:${PORT:-8090}}"

work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT

fail() {
  echo "FALHOU: $1" >&2
  exit 1
}

request() {
  curl -sS --max-time 20 -b "$work/jar" -c "$work/jar" "$@"
}

login() {
  local csrf
  request -o "$work/login.html" "$base/login"
  csrf=$(grep -oE '<input[^>]*name="_csrf"[^>]*>' "$work/login.html" | grep -oE 'value="[^"]*"' | head -1 | cut -d'"' -f2)
  [[ -n $csrf ]] || fail "a tela de acesso não trouxe o token CSRF"
  request -o /dev/null -w '%{redirect_url}' \
    --data-urlencode "_csrf=$csrf" \
    --data-urlencode "email=$CREW_ADMIN_EMAIL" \
    --data-urlencode "password=$1" \
    "$base/login"
}

request "$base/actuator/health/readiness" | grep -q '"UP"' || fail "a aplicação não está pronta"
echo "ok: aplicação pronta"

[[ $(request -o /dev/null -w '%{redirect_url}' "$base/") == */login* ]] || fail "visitante sem acesso não foi enviado ao login"
echo "ok: visitante vai para o login"

[[ $(login "senha-errada-de-proposito") == *error* ]] || fail "senha errada não foi recusada"
echo "ok: senha errada é recusada"

target=$(login "$CREW_ADMIN_PASSWORD")
[[ -n $target && $target != *login* ]] || fail "o acesso com a senha correta não funcionou"
[[ $(request -o /dev/null -w '%{http_code}' "$base/ventures") == 200 ]] || fail "a tela inicial não abriu"
echo "ok: acesso e tela inicial"

code=$(request -o /dev/null -w '%{http_code}' -X POST "$base/logout")
[[ $code == 403 ]] || fail "envio sem token CSRF deveria dar 403 e deu $code"
echo "ok: envio sem token CSRF é recusado"
