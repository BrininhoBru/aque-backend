# Deployer do aque: docker CLI + compose (da imagem base), bash (scripts), python3 e git.
# Os scripts NÃO ficam na imagem: são lidos do checkout montado a cada ciclo, então mudanças neles
# chegam com o próprio deploy do backend, sem rebuild. Rebuild só para trocar a imagem base.
FROM docker:29.10.2-cli@sha256:cc8dfc3346c62e18fef4a763004e6a4a09edbe23c2796b5a531bc416fea27439

RUN apk add --no-cache bash python3 git

# Um processo novo por ciclo (como o timer do comandou): um erro num ciclo não derruba o loop.
CMD ["sh", "-c", "while true; do python3 deployer/pull_deploy.py; sleep 60; done"]
