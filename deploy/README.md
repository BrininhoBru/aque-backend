# Deploy do aque no homelab (deploy por pull)

Produção roda no `homelab` (x86_64, só na rede local, atrás do Traefik em `http://aque.internal`),
a partir de um checkout deste repositório em `~/projects/aque`. O GitHub não alcança o homelab e não
guarda nenhuma credencial dele: o próprio homelab busca e implanta as imagens que o CI da `main`
publicou. Modelo adaptado do deploy por pull do `comandou-api` (`scripts/deploy/`).

## Como funciona

```
PR de release dev → main → ci.yml (push na main): test → build
                             publica ghcr.io/brininhobru/<repo>:<sha>
                             + artefato image-digest (sha256:…), só em run de push na main
aque-deployer (container, um ciclo a cada 60 s) — para backend e web, um de cada vez:
  1. git ls-remote → SHA do topo da main
  2. já no ar (state/deployed_<svc>) ou ignorado (state/ignore_<svc>)? próximo
  3. API do GitHub → artefato image-digest do run da main nesse SHA (sem artefato: espera)
  4. backend: checkout deste repositório nesse SHA (compose e scripts novos vêm junto)
  5. deployer/deploy.sh <svc> <sha>@<digest>:
       pull pelo digest → (backend) pg_dump → grava BACKEND_REF/WEB_REF no .env
       → up -d --wait → não ficou healthy? volta para a versão anterior e ignora o SHA
```

- **Por digest, não por tag**: uma tag pode ser publicada por qualquer workflow; o digest só existe
  no artefato que o build da `main` gerou.
- **Backend e web são independentes**: cada um é implantado quando a própria `main` publica imagem.
  Mudanças de contrato entre os dois precisam ser compatíveis com a versão anterior do outro lado.
- **Migrations sempre aditivas**: o rollback troca só a imagem, não desfaz o schema
  (ver `.claude/rules/migrations.md`).
- **Mudou `pull_deploy.py`, `deploy.sh` ou `backup.sh`?** Chega sozinho com o próximo deploy do
  backend (os scripts são lidos do checkout a cada ciclo). Mudou o `deployer/Dockerfile` ou o serviço
  `aque-deployer` no compose? `docker compose up -d --build aque-deployer` no homelab.

| Arquivo | Papel |
|---|---|
| `docker-compose.yml` | Postgres, backend, web (com healthcheck) e o `aque-deployer` |
| `deployer/pull_deploy.py` | ciclo do pull, rollback manual e gatilho do backup diário |
| `deployer/deploy.sh` | troca de versão de um serviço, com backup (backend) e rollback |
| `deployer/backup.sh` | `pg_dump` em `backups/` (10 pré-deploy, 14 diários) |
| `.env` / `deployer.env` | segredos e versões no ar; só no homelab (`.gitignore`) |
| `state/`, `backups/` | estado do deploy e dumps; só no homelab |

## Operação

```bash
cd ~/projects/aque/deploy
docker logs -f --timestamps aque-deployer        # o que o deploy fez (só loga quando algo muda)
docker compose exec aque-deployer python3 deployer/pull_deploy.py --dry-run   # o que implantaria
```

**Rollback manual** (SHA de um commit da `main`; o digest é buscado no artefato, que vale 30 dias —
depois disso, passe `<sha>@sha256:<digest>` copiado da linha "Implantando" do log):

```bash
docker compose exec aque-deployer python3 deployer/pull_deploy.py rollback backend <sha>
```

O pull daquele serviço fica parado até o próximo push na `main` (`state/ignore_<svc>`). Para
liberar antes, apague esse arquivo. O mesmo vale depois de um deploy que falhou no healthcheck.

**Restaurar o banco** (só se uma migration destrutiva escapou da regra; perde o que foi gravado
depois do dump):

```bash
docker compose stop aque-backend
docker compose exec -T aque-db sh -c 'pg_restore -U "$POSTGRES_USER" -d "$POSTGRES_DB" --clean --if-exists' < backups/<dump>
docker compose exec aque-deployer python3 deployer/pull_deploy.py rollback backend <sha de antes da migration>
```

## Bootstrap (uma vez)

1. Token fine-grained do GitHub: só `BrininhoBru/aque-backend` e `BrininhoBru/aque-web`,
   permissão **Actions: read**.
2. `git clone https://github.com/BrininhoBru/aque-backend ~/projects/aque`
3. `cd ~/projects/aque/deploy`, criar `.env` a partir de `.env.example` e `deployer.env` a partir de
   `deployer.env.example` (`chmod 600` nos dois). `BACKEND_REF`/`WEB_REF` = `<sha>@<digest>` do topo
   de cada `main` (o digest está no artefato `image-digest` do run), e o mesmo valor em
   `state/deployed_backend` / `state/deployed_web`.
4. `docker compose up -d --build`. O projeto se chama `aque-deploy`, então reusa o volume
   `aque-deploy_aque_db_data` do compose anterior (que precisa estar parado, sem `down -v`).
