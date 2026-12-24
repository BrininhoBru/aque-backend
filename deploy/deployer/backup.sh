#!/usr/bin/env bash
# Dump do Postgres do aque em deploy/backups/ (formato custom, para pg_restore).
#   backup.sh pre-deploy <sha7>   antes de cada deploy do backend (mantém os 10 últimos)
#   backup.sh daily               chamado pelo pull_deploy.py uma vez por dia (mantém os 14 últimos)
# ponytail: backup só no mesmo disco do homelab; cópia para fora da máquina fica para depois.
set -euo pipefail

TIPO="${1:-}"
case "$TIPO" in
  pre-deploy) [[ "${2:-}" =~ ^[0-9a-f]{7}$ ]] || { echo "Uso: backup.sh pre-deploy <sha7>" >&2; exit 2; }
              NOME="pre-deploy-$(date -u +%Y%m%dT%H%M%SZ)-$2.dump"; MANTER=10 ;;
  daily) NOME="daily-$(date -u +%Y%m%d).dump"; MANTER=14 ;;
  *) echo "Uso: backup.sh pre-deploy <sha7> | daily" >&2; exit 2 ;;
esac

cd "$(dirname "$0")/.."   # deploy/
mkdir -p backups
umask 077

# Grava num .tmp e só renomeia no fim: um dump interrompido nunca parece um backup válido.
# As credenciais vêm do ambiente do próprio container do banco.
docker compose exec -T aque-db sh -c 'pg_dump -U "$POSTGRES_USER" -d "$POSTGRES_DB" -Fc' > "backups/$NOME.tmp"
mv "backups/$NOME.tmp" "backups/$NOME"
echo "Backup gravado: deploy/backups/$NOME"

# Rotação por tipo: apaga os mais antigos além de MANTER (os nomes ordenam por data).
# shellcheck disable=SC2012 # nomes gerados por este script, sem espaços
ls -1 backups/"$TIPO"-*.dump | head -n -"$MANTER" | xargs -r rm -f
