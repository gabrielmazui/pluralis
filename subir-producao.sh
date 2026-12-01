#!/usr/bin/env bash
set -euo pipefail

project_dir=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)
cd -- "$project_dir"

compose_files=(
  docker-compose.yml
  docker-compose.production.yml
  .cloudflared/compose.production.yml
  docker-compose.tunnel-limits.yml
  docker-compose.report-ai.yml
)

for file in .env "${compose_files[@]}"; do
  if [[ ! -f "$file" ]]; then
    printf 'Arquivo necessário não encontrado: %s\n' "$file" >&2
    exit 1
  fi
done

compose=(docker compose --env-file .env --profile backup)
for file in "${compose_files[@]}"; do
  compose+=(-f "$file")
done

case "${1:-up}" in
  up)
    "${compose[@]}" config --quiet
    printf 'Subindo o Pluralis com Cloudflare Tunnel, transcrição e backup diário.\n'
    "${compose[@]}" up -d --build --remove-orphans --wait --wait-timeout 180
    "${compose[@]}" ps
    ;;
  down)
    "${compose[@]}" down
    ;;
  status)
    "${compose[@]}" ps -a
    ;;
  *)
    printf 'Uso: bash subir-producao.sh [up|down|status]\n' >&2
    exit 2
    ;;
esac
