-- #49: o import manual do .xlsx de "Posição" da B3 sai e a sincronização só-leitura com a
-- Pluggy (Open Finance) vira a fonte dos ativos de banco. A B3 não registra tudo (CDB de
-- liquidez diária emitido pelo próprio banco fica de fora), então o patrimônio ficava
-- incompleto.
--
-- DELETE de todos os ativos, manuais inclusos: decisão do dono do produto de começar do
-- zero. Os importados da B3 seriam duplicados pela primeira sincronização (não há como casar
-- uma posição da B3 com uma da Pluggy), e os manuais são recadastrados à mão.
--
-- external_code identificava a linha do extrato da B3 e não tem mais uso. A sincronização
-- substitui, por conexão, todas as linhas source=PLUGGY daquele pluggy_item_id — por isso o
-- índice nele, e nenhuma chave natural por posição.
DELETE FROM assets;

ALTER TABLE assets
    DROP COLUMN external_code;

ALTER TABLE assets
    ADD COLUMN source VARCHAR(10) NOT NULL CHECK (source IN ('MANUAL', 'PLUGGY')),
    ADD COLUMN institution VARCHAR(50),
    ADD COLUMN pluggy_item_id VARCHAR(36),
    ADD COLUMN subtype VARCHAR(50),
    ADD COLUMN quantity NUMERIC(20, 8),
    ADD COLUMN purchase_date DATE,
    ADD COLUMN value_date DATE;

-- CHECK criado inline na V7, com o nome gerado pelo Postgres
ALTER TABLE assets
    DROP CONSTRAINT assets_type_check;

ALTER TABLE assets
    ADD CONSTRAINT assets_type_check
        CHECK (type IN ('RENDA_FIXA', 'ACAO', 'FUNDO', 'CRIPTO', 'IMOVEL', 'OUTRO', 'CONTA'));

CREATE INDEX idx_assets_pluggy_item_id ON assets (pluggy_item_id);

-- estado de cada conexão configurada (PLUGGY_ITEM_IDS); a lista de conexões em si vem da
-- configuração, não desta tabela
CREATE TABLE pluggy_connections (
    item_id VARCHAR(36) PRIMARY KEY,
    institution VARCHAR(50) NOT NULL,
    last_attempt_at TIMESTAMP,
    last_success_at TIMESTAMP,
    last_error VARCHAR(100)
);
