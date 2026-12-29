-- #63: a sincronização apaga e recria as linhas source=PLUGGY, então o id do ativo muda a cada
-- vez. external_id guarda o id da Pluggy (investimento ou conta), estável entre sincronizações,
-- e original_value o valor aplicado, que a Pluggy só informa em renda fixa.
--
-- Nulos em ativo MANUAL e nos PLUGGY gravados antes desta migration: a próxima sincronização
-- os preenche. Sem UNIQUE de propósito: um id repetido na resposta não pode derrubar o sync.
ALTER TABLE assets
    ADD COLUMN external_id VARCHAR(100),
    ADD COLUMN original_value NUMERIC(15, 2);
