package com.aque.pluggy;

import lombok.extern.slf4j.Slf4j;

import java.util.ArrayList;
import java.util.List;

/**
 * Uma conexão da Pluggy configurada em {@code PLUGGY_ITEM_IDS}, no formato
 * {@code Instituição=<itemId>[:Pessoa]} separado por vírgula.
 *
 * @param personName nome da pessoa dona dos ativos da conexão, ou null
 */
@Slf4j
public record PluggyConnectionConfig(String institution, String itemId, String personName) {

    // tamanhos das colunas (pluggy_connections.institution/item_id, assets.institution/
    // pluggy_item_id): uma entrada maior estouraria a gravação no meio da sincronização
    private static final int INSTITUTION_MAX_LENGTH = 50;
    private static final int ITEM_ID_MAX_LENGTH = 36;

    public static List<PluggyConnectionConfig> parse(String value) {
        List<PluggyConnectionConfig> connections = new ArrayList<>();
        if (value == null) {
            return connections;
        }

        String[] entries = value.split(",");
        for (int position = 0; position < entries.length; position++) {
            String entry = entries[position].trim();
            if (entry.isEmpty()) {
                continue;
            }

            PluggyConnectionConfig connection = parseEntry(entry);
            if (connection == null) {
                // a entrada carrega o itemId: só a posição vai pro log
                log.warn("Entrada malformada na posição {} de PLUGGY_ITEM_IDS descartada", position + 1);
                continue;
            }
            connections.add(connection);
        }
        return connections;
    }

    private static PluggyConnectionConfig parseEntry(String entry) {
        int equals = entry.indexOf('=');
        if (equals < 0) {
            return null;
        }

        String institution = entry.substring(0, equals).trim();
        String rest = entry.substring(equals + 1);
        int colon = rest.indexOf(':');
        String itemId = (colon < 0 ? rest : rest.substring(0, colon)).trim();
        String personName = colon < 0 ? "" : rest.substring(colon + 1).trim();

        if (institution.isEmpty() || itemId.isEmpty()
                || institution.length() > INSTITUTION_MAX_LENGTH || itemId.length() > ITEM_ID_MAX_LENGTH) {
            return null;
        }
        return new PluggyConnectionConfig(institution, itemId, personName.isEmpty() ? null : personName);
    }
}
