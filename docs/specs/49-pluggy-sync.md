# Substituir o import da B3 pela sincronização com a Pluggy

- **Issue:** #49 — https://github.com/BrininhoBru/aque-backend/issues/49
- **Status:** Implemented
- **Repo:** BrininhoBru/aque-backend
- **Par no front:** BrininhoBru/aque-web#68 — `docs/specs/68-pluggy-sync.md` (mesma seção
  "Contrato de API")

## Problema

O patrimônio hoje entra pelo upload manual do `.xlsx` de "Posição" da B3
(`AssetService.importFromXlsx`). A B3 não registra todas as posições: CDBs de liquidez diária
emitidos pelo próprio banco não aparecem no extrato, então o patrimônio fica incompleto, e o
upload depende de alguém baixar e subir o arquivo.

Uma validação só-leitura contra a Pluggy (Open Finance, acesso pessoal via Pluggy Passport)
trouxe todas as posições dos bancos conectados, batendo com o que os apps dos bancos mostram.
A B3 sai por inteiro e a Pluggy vira a fonte dos ativos de banco. O cadastro manual continua
pra o que não vem de banco (imóvel, cripto etc.).

## Escopo

**Dentro:**
- Remover todo o import da B3 (endpoint, DTOs, lógica, dependência POI, testes, config de upload)
- Migration que apaga **todos** os ativos existentes (importados e manuais) e redesenha `assets`
- Cliente HTTP da Pluggy (primeira integração externa do projeto)
- Sincronização por conexão com substituição atômica, job diário às 07h e endpoint manual
- Endpoint de estado das conexões
- Bloquear edição/exclusão de ativo vindo da Pluggy
- Atualizar `.env.example`, `CLAUDE.md` e `.claude/docs/INTEGRATIONS.md` deste repositório

**Fora:**
- Qualquer mudança no `aque-web` (spec própria, mesma seção de contrato)
- Arquivos fora deste repositório (`docker-compose.dev.yml` e `fluxo-deploy-aque.md` ficam na
  pasta-mãe e são atualizados pela sessão orquestradora)
- Histórico/evolução do patrimônio, snapshots diários
- Reserva de emergência, metas, custo fixo, divisão de renda fixa
- Cartão de crédito como dívida (cartão é só ignorado)
- Aviso antecipado de vencimento do client secret
- Cadastro de conexões pela API/tela (itemIds ficam em variável de ambiente)
- Disparar atualização do banco na Pluggy (`PATCH /items`) — só lemos o que a Pluggy já tem
- Retry automático, fila, ShedLock

**Nunca:**
- Dado real (valores, nomes de ativos da carteira, itemId, client id/secret) em código, teste,
  log, commit, issue ou PR. O repositório é público. Testes usam valores fictícios.
- Logar valores monetários, nomes de ativos, itemId completo, apiKey ou secret.
- Mudar a interface pública além do que a seção "Contrato de API" define.

## Decisões (fechadas — não reabrir na implementação)

1. **Salvar e substituir.** Os dados da Pluggy são gravados em `assets`; a cada sincronização,
   por conexão, numa transação: apaga as linhas `source=PLUGGY` daquele `pluggy_item_id` e
   insere as novas. Idempotente por construção e independente da estabilidade do `id` da
   Pluggy. Não há upsert por código.
2. **Valor líquido.** `currentValue` = `balance` da Pluggy (líquido de IR/IOF — bate com o app
   do banco). Não usar `amount` (bruto).
3. **Conta corrente entra** como ativo do tipo novo `CONTA`. **Cartão (conta `CREDIT`) nunca
   entra.**
4. **Ativo manual continua** e nunca é tocado pela sincronização.
5. **Job diário às 07h (America/Sao_Paulo) + endpoint manual.** Conexões em variável de
   ambiente.
6. **Filtros:** ignorar posição com status `TOTAL_WITHDRAWAL`, saldo ≤ 0, data de valor mais
   de 30 dias antes do dia da sincronização, e contas `CREDIT`. Cada ignorado volta no
   resultado com o motivo.
7. **Pessoa por conexão**, na configuração.
8. **Tipos mapeados pro enum do aque** + `CONTA`; o subtipo cru da Pluggy é guardado.
9. **Falha numa conexão mantém os dados anteriores dela** e registra o erro; as outras
   conexões seguem.
10. **Uma linha por posição da Pluggy** (lotes do mesmo papel não são agregados).
11. **Breaking change:** commit `feat!:` (ou rodapé `BREAKING CHANGE:`), publicado junto com
    o PR do `aque-web`.

## Contrato de API

> Esta seção é idêntica na spec do `aque-web`. Qualquer divergência é bug de spec — pare e
> reporte, não "ajuste" de um lado só.

Todas as rotas abaixo exigem JWT (como o resto de `/assets`; sem token → 403). Prefixo `/api` vem do
context-path. Datas `YYYY-MM-DD`; data-hora ISO-8601 local (`2026-01-31T07:00:05`), como o
resto da API. Valores monetários são números JSON.

### `Asset` (resposta de `GET /assets`, `POST /assets`, `PUT /assets/{id}`)

```json
{
  "id": "uuid",
  "name": "string",
  "type": "RENDA_FIXA | ACAO | FUNDO | CRIPTO | IMOVEL | OUTRO | CONTA",
  "currentValue": 1234.56,
  "source": "MANUAL | PLUGGY",
  "institution": "string | null",
  "subtype": "string | null",
  "quantity": 10.5,
  "purchaseDate": "2026-01-31 | null",
  "valueDate": "2026-01-31 | null",
  "person": { "id": "uuid", "name": "string" } | null
}
```

- `externalCode` **deixa de existir**.
- `quantity` pode ser `null`. Em ativo `MANUAL`: `institution`, `subtype`, `quantity`,
  `purchaseDate` e `valueDate` são `null`.
- `pluggy_item_id` é interno e **não** é exposto.

### `AssetRequest` (corpo de `POST /assets` e `PUT /assets/{id}`) — inalterado

```json
{ "name": "string", "type": "<AssetType, inclui CONTA>", "currentValue": 0, "personId": "uuid | null" }
```

Cria/edita sempre `source=MANUAL`.

### `PUT /assets/{id}` e `DELETE /assets/{id}` em ativo `PLUGGY`

`409` com o corpo de erro padrão (`{ "status": 409, "message": "...", "timestamp": "..." }`):
- PUT: `"Ativo sincronizado pela Pluggy não pode ser editado"`
- DELETE: `"Ativo sincronizado pela Pluggy não pode ser excluído"`

### `POST /assets/sync` → `200`

```json
{
  "syncedAt": "2026-01-31T07:00:05",
  "connections": [
    {
      "institution": "string",
      "status": "SUCCESS | FAILED",
      "imported": 6,
      "totalValue": 1234.56,
      "ignored": [
        { "name": "string", "reason": "WITHDRAWN | ZERO_BALANCE | STALE | CREDIT_ACCOUNT" }
      ],
      "error": "string | null"
    }
  ]
}
```

- Uma entrada por conexão configurada, na ordem da configuração.
- `status=FAILED` ⇒ `imported=0`, `totalValue=0`, `ignored=[]`, `error` = código curto
  (o `code` devolvido pela Pluggy, ex. `USER_AUTHORIZATION_EXPIRED`, `CLIENT_SECRET_EXPIRED`;
  ou `PERSON_NOT_FOUND`, `PLUGGY_UNAVAILABLE` para falha de rede/5xx/resposta inválida).
- `status=SUCCESS` ⇒ `error=null`; `totalValue` = soma de `currentValue` gravados naquela
  conexão.
- Erros:
  - `409` `"Integração com a Pluggy não configurada"` — sem client id, secret ou conexões.
  - `409` `"Sincronização já em andamento"` — outra sincronização (job ou manual) rodando.

### `GET /assets/connections` → `200`

```json
[
  {
    "institution": "string",
    "lastAttemptAt": "2026-01-31T07:00:05 | null",
    "lastSuccessAt": "2026-01-31T07:00:05 | null",
    "lastError": "string | null"
  }
]
```

- Uma entrada por conexão **configurada** (mesma ordem do sync); conexão nunca sincronizada
  vem com os três campos `null`. Sem configuração → `[]` (não é erro).
- `lastError` é limpo (`null`) quando a tentativa seguinte dá certo.

### Removido

- `POST /assets/import` (multipart) — deixa de existir (404).

## Abordagem

### Migration `V10__replace_b3_import_with_pluggy.sql`

- `DELETE FROM assets;` (decisão do dono do produto: começar do zero; manuais inclusos).
- `ALTER TABLE assets DROP COLUMN external_code;`
- Adicionar: `source VARCHAR(10) NOT NULL CHECK (source IN ('MANUAL','PLUGGY'))`,
  `institution VARCHAR(50)`, `pluggy_item_id VARCHAR(36)`, `subtype VARCHAR(50)`,
  `quantity NUMERIC(20,8)`, `purchase_date DATE`, `value_date DATE`.
- Trocar o CHECK de `type` (criado inline na V7 — confirme o nome real com
  `\d assets`/`pg_constraint` no Testcontainers; o esperado é `assets_type_check`) para
  incluir `'CONTA'`.
- `CREATE INDEX idx_assets_pluggy_item_id ON assets (pluggy_item_id);`
- `CREATE TABLE pluggy_connections (item_id VARCHAR(36) PRIMARY KEY, institution VARCHAR(50)
  NOT NULL, last_attempt_at TIMESTAMP, last_success_at TIMESTAMP, last_error VARCHAR(100));`
- Comentário no topo explicando o porquê (padrão da V9).

### `asset/`

- `Asset`: remove `externalCode`; adiciona os campos novos com `@Column` (nomes acima);
  `source` como `@Enumerated(EnumType.STRING)`.
- `AssetType`: adiciona `CONTA`. Novo enum `AssetSource { MANUAL, PLUGGY }`.
- `AssetResponse`: segue o contrato (sem `externalCode`, com os campos novos).
- `AssetService`: remove `importFromXlsx` e tudo que só ele usa (`ImportTally`, `importSheet`,
  `upsert`, `findExisting`, `findMissing`, helpers de POI/planilha, constantes de coluna).
  `create` grava `source=MANUAL`; `update`/`delete` lançam `BusinessException(..., CONFLICT)`
  se `source=PLUGGY`, com as mensagens do contrato.
- `AssetRepository`: remove `findByExternalCode`,
  `findByNameIgnoreCaseAndTypeAndExternalCodeIsNull`, `findByExternalCodeIsNotNull`; adiciona
  `deleteBySourceAndPluggyItemId` (ou equivalente `@Modifying`).
- `AssetController`: remove `POST /assets/import`; adiciona `POST /assets/sync` e
  `GET /assets/connections` com OpenAPI completo em português (padrão dos endpoints atuais).
- DTOs removidos: `AssetImportResponse`, `AssetImportError`, `AssetImportSheetSummary`.
- Novos DTOs (records com `from()` quando fizer sentido): `AssetSyncResponse`,
  `ConnectionSyncResult`, `IgnoredPosition`, `PluggyConnectionResponse`.

### `pluggy/` (pacote novo, package-by-feature)

- **Configuração** — `@Value` (padrão do projeto, sem `@ConfigurationProperties`):
  - `app.pluggy.base-url=${PLUGGY_BASE_URL:https://api.pluggy.ai}`
  - `app.pluggy.client-id=${PLUGGY_CLIENT_ID:}`
  - `app.pluggy.client-secret=${PLUGGY_CLIENT_SECRET:}`
  - `app.pluggy.item-ids=${PLUGGY_ITEM_IDS:}`
  - Formato de `item-ids`: `Instituição=<itemId>[:Pessoa]` separados por vírgula, ex.
    `Banco Ação=<uuid>:Ana,BancoB=<uuid>`. `institution` = texto antes do `=`, `trim`, como está
    (acentos permitidos). `Pessoa` opcional, casada por nome sem diferenciar maiúsculas.
  - Parse numa função pura (`PluggyConnectionConfig.parse(String)` ou similar) → lista
    ordenada de `(institution, itemId, personName|null)`. Entrada malformada (sem `=`, itemId
    vazio) é descartada com `log.warn` sem expor o valor.
  - "Configurada" = client id, secret e ao menos uma conexão válida.
- **`PluggyClient`** — `RestClient` do Spring (sem lib nova), timeout de 30s:
  - `POST /auth` `{clientId, clientSecret}` → `apiKey`; cache em memória por 100 minutos
    (a chave vale 2h). Header `X-API-KEY` nas demais chamadas.
  - `GET /investments?itemId=&page=&pageSize=500` e `GET /accounts?itemId=&page=&pageSize=500`,
    percorrendo `totalPages`.
  - Erro HTTP 4xx → `PluggyException(code)` com o `code` do corpo da Pluggy (ou `HTTP_<status>`
    se não houver); 5xx, I/O, timeout ou JSON inválido → `PluggyException("PLUGGY_UNAVAILABLE")`.
    Nunca anexar corpo, apiKey ou secret na exceção/log.
  - Modelos internos (records) só com os campos usados: investimento (`id`, `name`, `code`,
    `type`, `subtype`, `balance`, `quantity`, `status`, `date`, `purchaseDate`) e conta
    (`type`, `subtype`, `name`, `balance`). Ignorar campos desconhecidos.
- **`PluggyAssetMapper`** — funções puras, recebem a data da sincronização:
  - Investimento → `Asset` ou `IgnoredPosition(name, reason)`. Ordem de avaliação dos motivos:
    `WITHDRAWN` (status `TOTAL_WITHDRAWAL`) → `ZERO_BALANCE` (`balance` nulo ou ≤ 0) →
    `STALE` (`date` anterior a `dataDaSync − 30 dias`; constante nomeada).
  - Tipo: `EQUITY` + subtype `REAL_ESTATE_FUND` → `FUNDO`; demais `EQUITY` → `ACAO`; `ETF` →
    `ACAO`; `MUTUAL_FUND` → `FUNDO`; `FIXED_INCOME` → `RENDA_FIXA`; `SECURITY`, `COE`,
    `OTHER` ou desconhecido → `OUTRO`.
  - Campos: `name` = `name` da Pluggy; `currentValue` = `balance` (escala 2, HALF_UP);
    `subtype` = subtype cru; `quantity`; `purchaseDate` e `valueDate` = datas da Pluggy
    (parte de data); `institution`, `person`, `pluggyItemId` da conexão; `source=PLUGGY`.
  - Conta `CREDIT` → `IgnoredPosition(name, CREDIT_ACCOUNT)`. Conta `BANK` com `balance` ≤ 0
    → `ZERO_BALANCE`. Conta `BANK` com saldo → `Asset` tipo `CONTA`, nome
    `"Conta corrente <institution>"` (subtype `CHECKING_ACCOUNT`) ou `"Poupança <institution>"`
    (`SAVINGS_ACCOUNT`), `valueDate` = data da sincronização, demais campos de investimento
    `null`.
- **`PluggySyncService`**:
  - Guarda de concorrência: `ReentrantLock.tryLock()`; ocupado → `409` do contrato.
  - Não configurado → `409` do contrato (endpoint) / `log.info` e retorna sem fazer nada (job).
  - Data da sincronização via `Clock` injetável (zona `America/Sao_Paulo`) — testável.
  - Por conexão, em ordem: resolve pessoa (não achou → `FAILED` `PERSON_NOT_FOUND`); chama a
    Pluggy **fora** de transação; mapeia; então, numa transação própria (`TransactionTemplate`,
    não `@Transactional` em chamada interna): `deleteBySourceAndPluggyItemId(PLUGGY, itemId)`,
    `saveAll`, upsert de `pluggy_connections` (`last_attempt_at`, `last_success_at`,
    `last_error=null`).
  - Falha (qualquer `PluggyException` ou erro inesperado) → não toca nos ativos daquela
    conexão; grava só `last_attempt_at` e `last_error` em transação própria; `log.error` sem
    dados sensíveis; segue pra próxima conexão.
  - `getConnections()` monta a lista do contrato a partir da configuração + tabela.
- **`PluggySyncJob`** — `@Component`, `@Lazy(false)` (prod usa
  `spring.main.lazy-initialization=true`), `@Scheduled(cron = "0 0 7 * * *", zone =
  "America/Sao_Paulo")`, delega ao service e loga só contagens. `409` de "em andamento" no job
  vira `log.info`, não erro.
- **Entidade `PluggyConnection`** + repositório para a tabela nova.
- `PersonRepository`: adicionar `findByNameIgnoreCase(String)`.

### Remoções fora do `asset/`

- `pom.xml`: remover `poi-ooxml`.
- `application.properties`: remover o bloco "Upload (import de posição da B3)"; adicionar o
  bloco `app.pluggy.*`.
- `.env.example`: `PLUGGY_CLIENT_ID=`, `PLUGGY_CLIENT_SECRET=`, `PLUGGY_ITEM_IDS=` (formato
  comentado, sem valores), `PLUGGY_BASE_URL` opcional comentado.
- `CLAUDE.md` / `.claude/docs/INTEGRATIONS.md`: registrar a Pluggy como primeira integração
  externa (o que é, variáveis, job, como rodar sem credenciais).

### Testes (TDD — teste falhando antes de cada código)

Convenções de `.claude/rules/testing.md` (nomes `cenario_condicao_resultado` em português como
o código existente, AssertJ, `isEqualByComparingTo` pra BigDecimal, `deleteAll()` no
`@BeforeEach`). `PluggyClient` é dependência externa: pode ser `@MockitoBean` em testes de
service/controller de integração; o próprio client é testado com `MockRestServiceServer`
(já no spring-test — sem WireMock).

## Critério de aceite

Remoção da B3
- [x] 1. `POST /assets/import` responde 405 (rota removida; `/assets/{id}` só aceita PUT/DELETE);
  rota inexistente responde 404 — `GlobalExceptionHandler` passa a mapear
  `NoResourceFoundException`→404 e `HttpRequestMethodNotSupportedException`→405, que antes
  viravam 500; nenhum `AssetImport*`, `XSSFWorkbook` ou import de
  `org.apache.poi` resta em `src/`; `poi-ooxml` saiu do `pom.xml`; o bloco de multipart saiu do
  `application.properties`.
- [x] 2. Após a V10 num banco com ativos (importados e manuais), `assets` fica vazia; a tabela
  tem as colunas novas, não tem `external_code`, aceita `type='CONTA'` e rejeita `source`
  fora de `MANUAL|PLUGGY`; `pluggy_connections` existe. Coberto por teste de integração.

Contrato e ativos manuais
- [x] 3. `GET /assets` devolve exatamente os campos do contrato (sem `externalCode`, sem
  `pluggyItemId`).
- [x] 4. `POST /assets` grava `source=MANUAL` e aceita `type=CONTA`.
- [x] 5. `PUT` e `DELETE` em ativo `PLUGGY` → 409 com as mensagens do contrato; em ativo
  `MANUAL` seguem funcionando como hoje.
- [x] 6. `GET /assets/net-worth` soma todos os ativos, inclusive `CONTA` e `PLUGGY`.

Mapeamento (testes unitários do mapper)
- [x] 7. Cada regra de tipo da Abordagem tem teste (incl. `REAL_ESTATE_FUND`→`FUNDO`,
  `STOCK`→`ACAO`, `FIXED_INCOME`→`RENDA_FIXA`, desconhecido→`OUTRO`).
- [x] 8. `currentValue` usa `balance`, nunca `amount` (teste com os dois diferentes).
- [x] 9. `TOTAL_WITHDRAWAL`→`WITHDRAWN`; saldo 0→`ZERO_BALANCE`; data de valor 31 dias antes
  →`STALE`; exatamente 30 dias antes → importa; ordem de precedência respeitada quando mais
  de um motivo se aplica.
- [x] 10. Conta `CREDIT` → `CREDIT_ACCOUNT`; conta corrente com saldo → `CONTA` com nome
  `"Conta corrente <institution>"`; poupança zerada → `ZERO_BALANCE`.
- [x] 11. Dois lotes do mesmo `code` viram dois ativos.

Configuração
- [x] 12. Parse aceita `Banco Ação=<id>:Ana,BancoB=<id>` (acento, pessoa opcional, espaços em volta)
  e descarta entrada malformada sem lançar exceção.

Cliente
- [x] 13. Com `MockRestServiceServer`: autentica uma vez e reusa a apiKey nas chamadas
  seguintes; percorre todas as páginas; 4xx vira `PluggyException` com o `code` da Pluggy;
  5xx vira `PLUGGY_UNAVAILABLE`; a mensagem da exceção não contém secret nem apiKey.

Sincronização (integração, Testcontainers, `PluggyClient` mockado)
- [x] 14. Sincronizar duas vezes com a mesma resposta deixa a mesma contagem e o mesmo total
  em `assets` (idempotência).
- [x] 15. Sincronizar com uma posição a menos remove essa posição (substituição, não upsert).
- [x] 16. Ativos `MANUAL` permanecem intactos após sincronizar.
- [x] 17. Com duas conexões, a segunda falhando: a primeira atualiza; os ativos anteriores da
  segunda continuam iguais; a resposta traz `FAILED` + `error` só na segunda;
  `pluggy_connections` registra `last_error` e mantém o `last_success_at` anterior.
- [x] 18. Pessoa da configuração inexistente → aquela conexão `FAILED` `PERSON_NOT_FOUND`.
- [x] 19. Resposta de `POST /assets/sync` segue o contrato (ordem da configuração, `imported`,
  `totalValue`, `ignored` com motivos).
- [x] 20. Sem configuração → `POST /assets/sync` 409 "não configurada"; `GET
  /assets/connections` → `[]`.
- [x] 21. Sincronização concorrente → a segunda recebe 409 "já em andamento".
- [x] 22. `GET /assets/connections` segue o contrato e limpa `lastError` após sucesso.
- [x] 23. Todos os endpoints novos exigem JWT: sem token → 403 (contrato 401/403 do
  `CLAUDE.md` — 401 é só login com credencial errada; não mudar isso).

Job e operação
- [x] 24. `PluggySyncJob` tem `@Lazy(false)` e o cron/zona da Abordagem; sem configuração, só
  loga e não lança.
- [x] 25. Nenhum log do pacote `pluggy` contém valor monetário, nome de ativo, itemId, apiKey ou
  secret (revisão de código).
- [x] 26. `.env.example`, `CLAUDE.md` e `INTEGRATIONS.md` atualizados; nenhum valor real em
  nenhum arquivo.
- [x] 27. `./mvnw test` passa por inteiro; commit da mudança é `feat!:` (ou com rodapé
  `BREAKING CHANGE:`).
