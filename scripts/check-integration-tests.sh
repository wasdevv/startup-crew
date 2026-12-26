#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."

allowed_to_skip=(
  dev.wasdevv.crew.infrastructure.knowledge.OllamaEmbeddingLiveIT
  dev.wasdevv.crew.web.evaluation.LivePromptEvaluationIT
)

is_allowed() {
  local name
  for name in "${allowed_to_skip[@]}"; do
    [[ $1 == "$name" ]] && return 0
  done
  return 1
}

total=0
allowed=0
failed=0

while IFS= read -r source; do
  total=$((total + 1))
  module=${source%%/src/test/*}
  class=${source#*/src/test/java/}
  class=${class%.java}
  class=${class//\//.}
  report="$module/target/surefire-reports/TEST-$class.xml"
  if [[ ! -f $report ]]; then
    echo "sem relatório: $class"
    failed=1
  elif ! grep -q '<testcase' "$report"; then
    echo "nenhum teste executado: $class"
    failed=1
  fi
done < <(find crew-*/src/test/java -name '*IT.java' | sort)

while IFS= read -r report; do
  class=${report##*/TEST-}
  class=${class%.xml}
  if is_allowed "$class"; then
    echo "ignorado de propósito: $class"
    allowed=$((allowed + 1))
  else
    echo "teste ignorado: $class"
    failed=1
  fi
done < <(find crew-*/target/surefire-reports -name 'TEST-*.xml' -exec grep -l '<skipped' {} + 2>/dev/null | sort)

echo "classes IT conferidas: $total, ignoradas de propósito: $allowed"
if [[ $total -eq 0 ]]; then
  echo "nenhuma classe IT encontrada"
  failed=1
fi
exit "$failed"
