package com.aque.asset;

import com.aque.BaseIntegrationTest;
import com.aque.asset.dto.request.AssetRequest;
import com.aque.person.Person;
import com.aque.person.PersonRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@AutoConfigureMockMvc
class AssetControllerTest extends BaseIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private AssetRepository assetRepository;

    @Autowired
    private PersonRepository personRepository;

    private Asset vale3;
    private Person bruno;

    @BeforeEach
    void setupAssets() {
        assetRepository.deleteAll();
        personRepository.deleteAll();

        bruno = new Person();
        bruno.setName("Bruno");
        personRepository.save(bruno);

        vale3 = new Asset();
        vale3.setName("VALE3");
        vale3.setType(AssetType.ACAO);
        vale3.setCurrentValue(new BigDecimal("314.48"));
        vale3.setPerson(bruno);
        vale3.setSource(AssetSource.MANUAL);
        assetRepository.save(vale3);

        // sem pessoa — prova que o filtro por personId realmente exclui, não só "não quebra"
        Asset semPessoa = new Asset();
        semPessoa.setName("BTCI11");
        semPessoa.setType(AssetType.FUNDO);
        semPessoa.setCurrentValue(new BigDecimal("204.60"));
        semPessoa.setSource(AssetSource.MANUAL);
        assetRepository.save(semPessoa);
    }

    @Test
    void listarAtivos_deveRetornarTodos() throws Exception {
        mockMvc.perform(get("/assets")
                        .header("Authorization", token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2));
    }

    @Test
    void listarAtivos_filtrandoPorPersonId() throws Exception {
        mockMvc.perform(get("/assets?personId=" + bruno.getId())
                        .header("Authorization", token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].name").value("VALE3"));
    }

    @Test
    void criarAtivo_deveRetornar201() throws Exception {
        String body = objectMapper.writeValueAsString(
                new AssetRequest("BTCI11", AssetType.FUNDO, new BigDecimal("204.60"), null));

        mockMvc.perform(post("/assets")
                        .header("Authorization", token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.name").value("BTCI11"))
                .andExpect(jsonPath("$.person").doesNotExist())
                .andExpect(jsonPath("$.goalStatus").value("PENDING"))
                .andExpect(jsonPath("$.goalId").value((Object) null));
    }

    @Test
    void criarAtivo_comValorNegativo_deveRetornar400() throws Exception {
        String body = objectMapper.writeValueAsString(
                new AssetRequest("BTCI11", AssetType.FUNDO, new BigDecimal("-1.00"), null));

        mockMvc.perform(post("/assets")
                        .header("Authorization", token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest());
    }

    @Test
    void criarAtivo_semTipo_deveRetornar400() throws Exception {
        String body = objectMapper.writeValueAsString(
                new AssetRequest("BTCI11", null, new BigDecimal("204.60"), null));

        mockMvc.perform(post("/assets")
                        .header("Authorization", token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest());
    }

    @Test
    void criarAtivo_comTipoForaDoEnum_deveRetornar400() throws Exception {
        // Diferente de "sem tipo" (violação de @NotNull) — aqui o valor existe mas não bate
        // com nenhuma constante de AssetType, falhando na desserialização do Jackson
        // (HttpMessageNotReadableException), não na validação Bean Validation.
        String body = "{\"name\":\"BTCI11\",\"type\":\"BITCOIN\",\"currentValue\":204.60,\"personId\":null}";

        mockMvc.perform(post("/assets")
                        .header("Authorization", token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest());
    }

    @Test
    void editarAtivo_deveRetornar200() throws Exception {
        String body = objectMapper.writeValueAsString(
                new AssetRequest("VALE3 Atualizado", AssetType.ACAO, new BigDecimal("400.00"), null));

        mockMvc.perform(put("/assets/" + vale3.getId())
                        .header("Authorization", token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("VALE3 Atualizado"));
    }

    @Test
    void editarAtivo_mudandoTipo_deveRefletirNovoTipo() throws Exception {
        String body = objectMapper.writeValueAsString(
                new AssetRequest("VALE3", AssetType.OUTRO, new BigDecimal("314.48"), null));

        mockMvc.perform(put("/assets/" + vale3.getId())
                        .header("Authorization", token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.type").value("OUTRO"));
    }

    @Test
    void editarAtivoInexistente_deveRetornar404() throws Exception {
        String body = objectMapper.writeValueAsString(
                new AssetRequest("X", AssetType.OUTRO, BigDecimal.ZERO, null));

        mockMvc.perform(put("/assets/00000000-0000-0000-0000-000000000000")
                        .header("Authorization", token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isNotFound());
    }

    @Test
    void ativoNaoEncontrado_deveRetornar404() throws Exception {
        mockMvc.perform(delete("/assets/00000000-0000-0000-0000-000000000000")
                        .header("Authorization", token))
                .andExpect(status().isNotFound());
    }

    @Test
    void excluirAtivo_deveRetornar204() throws Exception {
        mockMvc.perform(delete("/assets/" + vale3.getId())
                        .header("Authorization", token))
                .andExpect(status().isNoContent());
    }

    @Test
    void patrimonioTotal_deveRetornarSoma() throws Exception {
        mockMvc.perform(get("/assets/net-worth")
                        .header("Authorization", token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalValue").value(519.08));
    }

    @Test
    void importarPosicaoB3_endpointRemovido_deveRetornar405() throws Exception {
        // /assets/{id} casa o caminho, mas só aceita PUT/DELETE
        mockMvc.perform(multipart("/assets/import")
                        .file("file", new byte[]{1})
                        .header("Authorization", token))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.status").value(405))
                .andExpect(jsonPath("$.message").value("Método não permitido"))
                .andExpect(jsonPath("$.timestamp").exists());
    }

    @Test
    void rotaInexistente_deveRetornar404() throws Exception {
        mockMvc.perform(get("/assets/import/inexistente")
                        .header("Authorization", token))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.message").value("Recurso não encontrado"))
                .andExpect(jsonPath("$.timestamp").exists());
    }

    @Test
    void listarAtivos_ativoPluggy_trazExatamenteOsCamposDoContrato() throws Exception {
        assetRepository.deleteAll();
        pluggyAsset("CDB FICTICIO", AssetType.RENDA_FIXA, "100.00");

        MvcResult result = mockMvc.perform(get("/assets").header("Authorization", token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].source").value("PLUGGY"))
                .andExpect(jsonPath("$[0].institution").value("Banco Ficticio"))
                .andExpect(jsonPath("$[0].subtype").value("CDB"))
                .andExpect(jsonPath("$[0].quantity").value(2.5))
                .andExpect(jsonPath("$[0].purchaseDate").value("2026-01-15"))
                .andExpect(jsonPath("$[0].valueDate").value("2026-01-31"))
                .andExpect(jsonPath("$[0].person.name").value("Bruno"))
                .andReturn();

        var fields = JsonMapper.builder().build()
                .readTree(result.getResponse().getContentAsString()).get(0).propertyNames();
        assertThat(fields).containsExactlyInAnyOrder(
                "id", "name", "type", "currentValue", "source", "institution", "subtype",
                "quantity", "purchaseDate", "valueDate", "person", "goalStatus", "goalId");
    }

    @Test
    void listarAtivos_ativoManual_trazCamposDaPluggyNulos() throws Exception {
        mockMvc.perform(get("/assets?personId=" + bruno.getId()).header("Authorization", token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].source").value("MANUAL"))
                .andExpect(jsonPath("$[0].institution").isEmpty())
                .andExpect(jsonPath("$[0].subtype").isEmpty())
                .andExpect(jsonPath("$[0].quantity").isEmpty())
                .andExpect(jsonPath("$[0].purchaseDate").isEmpty())
                .andExpect(jsonPath("$[0].valueDate").isEmpty());
    }

    @Test
    void criarAtivo_tipoConta_gravaSourceManual() throws Exception {
        String body = objectMapper.writeValueAsString(
                new AssetRequest("Conta ficticia", AssetType.CONTA, new BigDecimal("10.00"), null));

        mockMvc.perform(post("/assets")
                        .header("Authorization", token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.type").value("CONTA"))
                .andExpect(jsonPath("$.source").value("MANUAL"));
    }

    @Test
    void editarAtivo_ativoPluggy_deveRetornar409() throws Exception {
        Asset pluggy = pluggyAsset("CDB FICTICIO", AssetType.RENDA_FIXA, "100.00");
        String body = objectMapper.writeValueAsString(
                new AssetRequest("X", AssetType.OUTRO, BigDecimal.ONE, null));

        mockMvc.perform(put("/assets/" + pluggy.getId())
                        .header("Authorization", token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.message").value("Ativo sincronizado pela Pluggy não pode ser editado"))
                .andExpect(jsonPath("$.timestamp").exists());
    }

    @Test
    void excluirAtivo_ativoPluggy_deveRetornar409() throws Exception {
        Asset pluggy = pluggyAsset("CDB FICTICIO", AssetType.RENDA_FIXA, "100.00");

        mockMvc.perform(delete("/assets/" + pluggy.getId()).header("Authorization", token))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Ativo sincronizado pela Pluggy não pode ser excluído"));
    }

    @Test
    void patrimonioTotal_comContaEAtivoPluggy_somaTodos() throws Exception {
        pluggyAsset("Conta corrente Banco Ficticio", AssetType.CONTA, "80.92");
        pluggyAsset("CDB FICTICIO", AssetType.RENDA_FIXA, "400.00");

        mockMvc.perform(get("/assets/net-worth").header("Authorization", token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalValue").value(1000.00));
    }

    @Test
    void sincronizar_semConfiguracaoDaPluggy_deveRetornar409() throws Exception {
        mockMvc.perform(post("/assets/sync").header("Authorization", token))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Integração com a Pluggy não configurada"));
    }

    @Test
    void listarConexoes_semConfiguracaoDaPluggy_retornaListaVazia() throws Exception {
        mockMvc.perform(get("/assets/connections").header("Authorization", token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void sincronizar_semToken_deveRetornar403() throws Exception {
        mockMvc.perform(post("/assets/sync"))
                .andExpect(status().isForbidden());
    }

    @Test
    void listarConexoes_semToken_deveRetornar403() throws Exception {
        mockMvc.perform(get("/assets/connections"))
                .andExpect(status().isForbidden());
    }

    private Asset pluggyAsset(String name, AssetType type, String value) {
        Asset asset = new Asset();
        asset.setName(name);
        asset.setType(type);
        asset.setCurrentValue(new BigDecimal(value));
        asset.setSource(AssetSource.PLUGGY);
        asset.setInstitution("Banco Ficticio");
        asset.setPluggyItemId("00000000-0000-0000-0000-0000000000aa");
        asset.setSubtype("CDB");
        asset.setQuantity(new BigDecimal("2.5"));
        asset.setPurchaseDate(LocalDate.of(2026, 1, 15));
        asset.setValueDate(LocalDate.of(2026, 1, 31));
        asset.setPerson(bruno);
        return assetRepository.save(asset);
    }
}
