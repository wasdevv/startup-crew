#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."

total=0
failed=0
while IFS= read -r source; do
  total=$((total + 1))
  module=${source%%/src/test/*}
  class=${source#*/src/test/java/}
  class=${class%.java}
  report="$module/target/surefire-reports/TEST-${class//\//.}.xml"
  if [[ ! -f $report ]]; then
    echo "sem relatório: $class"
    failed=1
  elif grep -q '<skipped' "$report"; then
    echo "teste ignorado: $class"
    failed=1
  elif ! grep -q '<testcase' "$report"; then
    echo "nenhum teste executado: $class"
    failed=1
  fi
done < <(find crew-*/src/test/java -name '*IT.java' | sort)

echo "classes IT conferidas: $total"
if [[ $total -eq 0 ]]; then
  echo "nenhuma classe IT encontrada"
  failed=1
fi
exit "$failed"
