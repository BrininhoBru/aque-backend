#!/usr/bin/env python3
"""Deploy por pull do aque: o homelab implanta sozinho as imagens que o CI da main publicou.

Adaptado de comandou-api/scripts/deploy/pull-deploy.py. Roda no container aque-deployer, um
processo por ciclo (a cada 60 s). Para cada serviço (backend, web), a cada execução:
  1. lê o SHA do topo da main do repositório (git ls-remote; os repositórios são públicos);
  2. se ele já está no ar ou deve ser ignorado (state/ignore_<svc>), passa para o próximo;
  3. pela API do GitHub (token fine-grained só leitura, `Actions: read`), acha o run do ci.yml
     disparado por push na main nesse SHA e baixa o artefato `image-digest`. O artefato só existe
     depois que o build passou, e só um run de push na main o produz;
  4. backend: põe o checkout do aque-backend nesse SHA (compose e scripts novos vêm junto);
  5. chama deploy.sh <svc> <sha>@<digest>, que faz backup, troca e rollback.
Também faz o backup diário do banco quando o último tem mais de 24 h.

Uso (de dentro do container, `docker compose exec aque-deployer ...`):
  python3 deployer/pull_deploy.py                         um ciclo (o que o loop roda)
  python3 deployer/pull_deploy.py --dry-run               mostra o que implantaria, sem implantar
  python3 deployer/pull_deploy.py rollback <svc> <sha>    implanta um SHA anterior da main
Só biblioteca padrão.
"""
import fcntl
import glob
import http.client
import io
import json
import os
import re
import subprocess
import sys
import time
import urllib.error
import urllib.request
import zipfile

SERVICOS = {"backend": "BrininhoBru/aque-backend", "web": "BrininhoBru/aque-web"}
WORKFLOW = ".github/workflows/ci.yml"
DEPLOY = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))  # deploy/
REPO_DIR = os.path.dirname(DEPLOY)  # checkout do aque-backend
STATE = os.path.join(DEPLOY, "state")
# deploy.sh sai 6 quando nada mudou (pull ou backup falhou): tenta de novo no próximo ciclo.
FALHA_SEM_EFEITO = 6
UM_DIA = 24 * 60 * 60


class SemRedirect(urllib.request.HTTPRedirectHandler):
    """O download do artefato redireciona para um storage com URL assinada: o token não
    pode ir junto (seria vazado para outro host e o storage recusaria a requisição)."""

    def redirect_request(self, *args, **kwargs):
        return None


def api(repo, caminho, token):
    req = urllib.request.Request(
        f"https://api.github.com/repos/{repo}{caminho}",
        headers={
            "Authorization": f"Bearer {token}",
            "Accept": "application/vnd.github+json",
            "X-GitHub-Api-Version": "2022-11-28",
            "User-Agent": "aque-pull-deploy",
        },
    )
    try:
        with urllib.request.build_opener(SemRedirect).open(req, timeout=30) as resp:
            return resp.read()
    except urllib.error.HTTPError as erro:
        if erro.code in (301, 302, 303, 307, 308):
            with urllib.request.urlopen(erro.headers["Location"], timeout=60) as resp:
                return resp.read()
        raise


def git(*args):
    try:
        return subprocess.run(
            ["git", "-C", REPO_DIR, *args], check=True, capture_output=True, text=True, timeout=120
        ).stdout.strip()
    except subprocess.CalledProcessError as erro:
        raise RuntimeError(f"git {' '.join(args)}: {erro.stderr.strip()}") from erro


def ler(nome):
    try:
        with open(os.path.join(STATE, nome)) as f:
            return f.read().strip()
    except FileNotFoundError:
        return ""


def gravar(nome, conteudo):
    with open(os.path.join(STATE, nome), "w") as f:
        f.write(conteudo + "\n")


def avisar(svc, mensagem, simular):
    """Imprime a mensagem de espera só quando ela muda (em --dry-run, sempre, sem gravar)."""
    if simular:
        print(f"[{svc}] {mensagem}")
    elif ler(f"aviso_{svc}") != mensagem:
        print(f"[{svc}] {mensagem}")
        gravar(f"aviso_{svc}", mensagem)


def topo_da_main(repo):
    saida = subprocess.run(
        ["git", "ls-remote", f"https://github.com/{repo}", "refs/heads/main"],
        check=True, capture_output=True, text=True, timeout=60,
        cwd="/",  # sem descobrir o repositório do diretório atual: o ls-remote não precisa dele
    ).stdout.split()
    head = saida[0] if saida else ""
    if not re.fullmatch(r"[0-9a-f]{40}", head):
        raise ValueError(f"SHA inesperado no ls-remote de {repo}: {head!r}")
    return head


def digest_do_run(repo, sha, token):
    """Devolve (digest, url do run), ou (None, "terminado" | "aguardando") sem imagem pronta."""
    consulta = f"/actions/runs?branch=main&event=push&head_sha={sha}&per_page=20"
    runs = [
        r
        for r in json.loads(api(repo, consulta, token))["workflow_runs"]
        if r["path"] == WORKFLOW and r["head_sha"] == sha and r["head_branch"] == "main" and r["event"] == "push"
    ]
    for run in runs:
        artefatos = json.loads(api(repo, f"/actions/runs/{run['id']}/artifacts?name=image-digest", token))
        validos = [a for a in artefatos["artifacts"] if not a["expired"]]
        if validos:
            pacote = zipfile.ZipFile(io.BytesIO(api(repo, f"/actions/artifacts/{validos[0]['id']}/zip", token)))
            digest = pacote.read("image-digest.txt").decode().strip()
            if not re.fullmatch(r"sha256:[0-9a-f]{64}", digest):
                raise ValueError(f"artefato image-digest inválido no run {run['html_url']}: {digest!r}")
            return digest, run["html_url"]
    if runs and all(r["status"] == "completed" for r in runs):
        return None, "terminado"
    return None, "aguardando"


def implantar(svc, sha, digest):
    """Põe o checkout no SHA (só backend) e chama o deploy.sh. Devolve o código de saída."""
    if svc == "backend":
        git("-c", "gc.autoDetach=false", "fetch", "--quiet", "origin", "main")
        git("checkout", "--quiet", "--detach", sha)
    return subprocess.run([os.path.join(DEPLOY, "deployer", "deploy.sh"), svc, f"{sha}@{digest}"]).returncode


def ciclo_servico(svc, token, simular):
    repo = SERVICOS[svc]
    head = topo_da_main(repo)
    # Sem log quando não há nada novo: roda a cada minuto.
    if ler(f"deployed_{svc}").split("@")[0] == head or ler(f"ignore_{svc}") == head:
        return
    digest, info = digest_do_run(repo, head, token)
    if digest is None:
        if info == "terminado":
            # Sem marcar o commit: se um re-run do CI publicar a imagem, ela é implantada.
            avisar(svc, f"O CI da main terminou sem publicar imagem para {head}; aguardando re-run ou novo push.", simular)
        else:
            avisar(svc, f"Imagem de {head} ainda não publicada pelo CI da main; aguardando.", simular)
        return
    if simular:
        print(f"[{svc}] [dry-run] implantaria {head}@{digest} (run {info})")
        return
    print(f"[{svc}] Implantando {head}@{digest} (run {info})", flush=True)
    codigo = implantar(svc, head, digest)
    if codigo == FALHA_SEM_EFEITO:
        print(f"[{svc}] Nada foi alterado; nova tentativa no próximo ciclo.", file=sys.stderr)
    elif codigo != 0:
        gravar(f"ignore_{svc}", head)
        print(f"[{svc}] Deploy de {head} falhou; não será tentado de novo até um novo push na main.", file=sys.stderr)


def backup_diario():
    """Roda o backup diário quando o último daily-*.dump tem mais de 24 h (ou não existe)."""
    dumps = glob.glob(os.path.join(DEPLOY, "backups", "daily-*.dump"))
    if dumps and time.time() - max(os.path.getmtime(d) for d in dumps) < UM_DIA:
        return
    if subprocess.run([os.path.join(DEPLOY, "deployer", "backup.sh"), "daily"]).returncode != 0:
        print("Backup diário falhou; nova tentativa no próximo ciclo.", file=sys.stderr)


def rollback(svc, alvo, token):
    """Implanta um SHA da main que não é o topo; o pull fica parado até o próximo push na main."""
    if svc not in SERVICOS or not re.fullmatch(r"[0-9a-f]{40}(@sha256:[0-9a-f]{64})?", alvo):
        print("Uso: pull_deploy.py rollback backend|web <sha de 40 hex>[@sha256:<digest>]", file=sys.stderr)
        return 2
    repo = SERVICOS[svc]
    sha, _, digest = alvo.partition("@")
    comparacao = json.loads(api(repo, f"/compare/{sha}...main", token))
    if comparacao["status"] not in ("ahead", "identical"):
        print(f"Recusado: {sha} não pertence à main de {repo}.", file=sys.stderr)
        return 3
    if svc == "backend":
        # O rollback do backend faz checkout do SHA: um commit anterior a deploy/ ficaria sem deploy.sh.
        git("-c", "gc.autoDetach=false", "fetch", "--quiet", "origin", "main")
        if subprocess.run(["git", "-C", REPO_DIR, "cat-file", "-e", f"{sha}:deploy/deployer/deploy.sh"]).returncode != 0:
            print(f"Recusado: {sha} é anterior ao deploy por pull (sem deploy/deployer/deploy.sh).", file=sys.stderr)
            return 5
    if not digest:
        digest, info = digest_do_run(repo, sha, token)
        if digest is None:
            print(f"Sem artefato image-digest para {sha} (expira em 30 dias); passe <sha>@<digest> do log.", file=sys.stderr)
            return 3
    topo = topo_da_main(repo)
    if sha != topo:
        gravar(f"ignore_{svc}", topo)
        print(f"SHA fora do topo da main: o pull de {svc} fica parado até o próximo push na main.")
    print(f"[{svc}] Rollback manual para {sha}@{digest}", flush=True)
    return implantar(svc, sha, digest)


def main():
    args = sys.argv[1:]
    simular = "--dry-run" in args
    # Fora do ambiente: deploy.sh, git e docker (processos filhos) não precisam do token.
    token = os.environ.pop("AQUE_GITHUB_TOKEN", "")
    if not token:
        print("AQUE_GITHUB_TOKEN não definido (deploy/deployer.env).", file=sys.stderr)
        return 1
    os.makedirs(STATE, exist_ok=True)

    # Um deploy por vez: o loop e um rollback manual disputariam .env, checkout e estado.
    lock = open(os.path.join(STATE, ".lock"), "w")
    try:
        fcntl.flock(lock, fcntl.LOCK_EX | fcntl.LOCK_NB)
    except BlockingIOError:
        print("Outro deploy em andamento; tente de novo quando ele terminar.", file=sys.stderr)
        return 4

    if args[:1] == ["rollback"]:
        return rollback(*(args[1:3] + ["", ""])[:2], token)

    falhou = False
    for svc in SERVICOS:
        # Um serviço com erro (rede, API) não impede o outro de ser implantado.
        try:
            ciclo_servico(svc, token, simular)
        except (OSError, http.client.HTTPException, subprocess.SubprocessError,
                zipfile.BadZipFile, RuntimeError, ValueError, KeyError) as erro:
            print(f"[{svc}] Erro: {erro}", file=sys.stderr)
            falhou = True
    if not simular:
        backup_diario()
    return 1 if falhou else 0


if __name__ == "__main__":
    sys.exit(main())
