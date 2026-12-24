#!/usr/bin/env bash
# Implanta <serviço> na versão <sha>@sha256:<digest> e volta para a anterior se ela não ficar
# saudável. Chamado pelo pull_deploy.py (deploy automático e rollback manual), já com o lock.
# Adaptado de comandou-api/scripts/deploy/deploy.sh.
#
# Saídas: 0 implantado | 1 falhou (rollback tentado) | 2 uso errado
#         6 falha sem efeito (pull ou backup): nada mudou, o pull tenta de novo no próximo ciclo
set -euo pipefail

SVC="${1:-}"
NOVA="${2:-}"
case "$SVC" in
  backend) VAR=BACKEND_REF; SERVICE=aque-backend; REPO=aque-backend ;;
  web) VAR=WEB_REF; SERVICE=aque-web; REPO=aque-web ;;
  *) echo "Uso: deploy.sh backend|web <sha>@sha256:<digest>" >&2; exit 2 ;;
esac
if [[ ! "$NOVA" =~ ^[0-9a-f]{40}@sha256:[0-9a-f]{64}$ ]]; then
  echo "Uso: deploy.sh backend|web <sha de 40 hex>@sha256:<digest de 64 hex>" >&2
  exit 2
fi

cd "$(dirname "$0")/.."   # deploy/
mkdir -p state
ANTERIOR="$(cat "state/deployed_$SVC" 2>/dev/null || true)"

definir_ref() {
  if grep -q "^$VAR=" .env; then
    sed -i "s/^$VAR=.*/$VAR=$1/" .env
  else
    printf '%s=%s\n' "$VAR" "$1" >> .env
  fi
}

# Encadeado com && porque `set -e` não vale dentro de funções chamadas em condição.
subir() {
  env "$VAR=$1" docker compose pull --quiet "$SERVICE" &&
    definir_ref "$1" &&
    docker compose up -d --wait --wait-timeout 180 "$SERVICE"
}

# Sem a imagem nova não há o que trocar: sai sem mexer no .env nem no container atual.
if ! env "$VAR=$NOVA" docker compose pull --quiet "$SERVICE"; then
  echo "Falha ao baixar a imagem $NOVA: nada foi alterado, a versão atual segue no ar." >&2
  exit 6
fi

# O Flyway migra o banco no boot do backend: sem backup, não implanta.
if [ "$SVC" = backend ] && ! ./deployer/backup.sh pre-deploy "${NOVA:0:7}"; then
  echo "Backup pré-deploy falhou: nada foi alterado, nova tentativa no próximo ciclo." >&2
  exit 6
fi

if definir_ref "$NOVA" && docker compose up -d --wait --wait-timeout 180 "$SERVICE"; then
  echo "$NOVA" > "state/deployed_$SVC"
  echo "Deploy saudável: $SVC $NOVA"
  # Imagens do aque fora de uso (as de outros projetos do homelab não são tocadas). Um rollback
  # baixa de novo pelo digest.
  docker image prune -af --filter "label=org.opencontainers.image.source=https://github.com/BrininhoBru/$REPO" > /dev/null || true
  exit 0
fi

echo "Deploy de $SVC $NOVA falhou (up ou healthcheck) — últimos logs:" >&2
docker compose logs --tail=100 "$SERVICE" >&2 || true

if [ -z "$ANTERIOR" ]; then
  echo "Sem versão anterior em state/deployed_$SVC: rollback impossível, verificar manualmente." >&2
elif [ "$ANTERIOR" = "$NOVA" ]; then
  echo "A versão anterior registrada é a mesma ($NOVA): nada para reverter, verificar manualmente." >&2
else
  echo "Rollback de $SVC para $ANTERIOR" >&2
  if subir "$ANTERIOR"; then
    echo "Rollback concluído: $ANTERIOR no ar" >&2
  else
    echo "ROLLBACK FALHOU: verificar o homelab manualmente" >&2
  fi
fi
exit 1
