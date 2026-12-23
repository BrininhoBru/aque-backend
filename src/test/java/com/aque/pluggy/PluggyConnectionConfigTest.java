package com.aque.pluggy;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class PluggyConnectionConfigTest {

    private static final String ITEM_A = "11111111-1111-1111-1111-111111111111";
    private static final String ITEM_B = "22222222-2222-2222-2222-222222222222";

    @Test
    void parse_entradaComAcentoPessoaOpcionalEEspacos_preservaOrdemECampos() {
        List<PluggyConnectionConfig> connections =
                PluggyConnectionConfig.parse(" Banco Ação = " + ITEM_A + " : Ana , BancoB=" + ITEM_B + " ");

        assertThat(connections).containsExactly(
                new PluggyConnectionConfig("Banco Ação", ITEM_A, "Ana"),
                new PluggyConnectionConfig("BancoB", ITEM_B, null));
    }

    @Test
    void parse_entradaSemIgual_eDescartadaSemLancar() {
        List<PluggyConnectionConfig> connections =
                PluggyConnectionConfig.parse("BancoSemIgual" + ITEM_A + ",BancoB=" + ITEM_B);

        assertThat(connections).containsExactly(new PluggyConnectionConfig("BancoB", ITEM_B, null));
    }

    @Test
    void parse_entradaComItemIdVazio_eDescartadaSemLancar() {
        List<PluggyConnectionConfig> connections =
                PluggyConnectionConfig.parse("Banco Ação= :Ana,BancoB=" + ITEM_B + ",=" + ITEM_A);

        assertThat(connections).containsExactly(new PluggyConnectionConfig("BancoB", ITEM_B, null));
    }

    @Test
    void parse_valorVazioOuNulo_retornaListaVazia() {
        assertThat(PluggyConnectionConfig.parse("")).isEmpty();
        assertThat(PluggyConnectionConfig.parse(null)).isEmpty();
        assertThat(PluggyConnectionConfig.parse(" , ")).isEmpty();
    }

    @Test
    void parse_instituicaoMaiorQue50Caracteres_eDescartadaSemLancar() {
        List<PluggyConnectionConfig> connections =
                PluggyConnectionConfig.parse("X".repeat(51) + "=" + ITEM_A + ",BancoB=" + ITEM_B);

        assertThat(connections).containsExactly(new PluggyConnectionConfig("BancoB", ITEM_B, null));
    }

    @Test
    void parse_itemIdMaiorQue36Caracteres_eDescartadoSemLancar() {
        List<PluggyConnectionConfig> connections =
                PluggyConnectionConfig.parse("Banco Ação=" + ITEM_A + "0,BancoB=" + ITEM_B);

        assertThat(connections).containsExactly(new PluggyConnectionConfig("BancoB", ITEM_B, null));
    }

    @Test
    void parse_limitesExatos_saoAceitos() {
        String institution = "X".repeat(50);

        assertThat(PluggyConnectionConfig.parse(institution + "=" + ITEM_A))
                .containsExactly(new PluggyConnectionConfig(institution, ITEM_A, null));
    }
}
