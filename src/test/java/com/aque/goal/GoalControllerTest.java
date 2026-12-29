package com.aque.goal;

import com.aque.BaseIntegrationTest;
import com.aque.asset.AssetRepository;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@AutoConfigureMockMvc
class GoalControllerTest extends BaseIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private GoalRepository goalRepository;

    @Autowired
    private AssetRepository assetRepository;

    @Autowired
    private GoalLinkRepository goalLinkRepository;

    @MockitoBean
    private Clock clock;

    @BeforeEach
    void setup() {
        assetRepository.deleteAll();
        goalLinkRepository.deleteAll();
        goalRepository.deleteAll();
        // 2026-10-15 em America/Sao_Paulo (ainda dia 16 em UTC)
        when(clock.instant()).thenReturn(Instant.parse("2026-10-16T01:00:00Z"));
        when(clock.getZone()).thenReturn(ZoneId.of("America/Sao_Paulo"));
    }

    private ResultActions send(HttpMethod method, String url, String body) throws Exception {
        return mockMvc.perform(request(method, url)
                .header("Authorization", token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body));
    }

    private String create(String body) throws Exception {
        String response = send(HttpMethod.POST, "/goals", body)
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(response).get("id").asText();
    }

    private String createNamed(String name) throws Exception {
        return create("{\"name\":\"" + name + "\"}");
    }

    private ResultActions list() throws Exception {
        return send(HttpMethod.GET, "/goals", "").andExpect(status().isOk());
    }

    @Test
    void criar_comAlvoEData_retornaContratoCompleto() throws Exception {
        send(HttpMethod.POST, "/goals",
                "{\"name\":\"Pintar a casa\",\"targetAmount\":1000,\"targetDate\":\"2027-01-31\"}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").isNotEmpty())
                .andExpect(jsonPath("$.name").value("Pintar a casa"))
                .andExpect(jsonPath("$.targetAmount").value(1000.0))
                .andExpect(jsonPath("$.targetDate").value("2027-01-31"))
                .andExpect(jsonPath("$.savedAmount").value(0))
                .andExpect(jsonPath("$.remainingAmount").value(1000.0))
                // outubro -> janeiro = 3 meses, arredondado para cima
                .andExpect(jsonPath("$.monthlyAmount").value(333.34))
                .andExpect(jsonPath("$.completedAt").value((Object) null));
    }

    @Test
    void criar_semAlvoNemData_calculosNulos() throws Exception {
        createNamed("Reserva");

        list().andExpect(jsonPath("$[0].targetAmount").value((Object) null))
                .andExpect(jsonPath("$[0].targetDate").value((Object) null))
                .andExpect(jsonPath("$[0].savedAmount").value(0))
                .andExpect(jsonPath("$[0].remainingAmount").value((Object) null))
                .andExpect(jsonPath("$[0].monthlyAmount").value((Object) null));
    }

    @Test
    void criar_comAlvoSemData_temFaltaSemValorPorMes() throws Exception {
        create("{\"name\":\"PS5\",\"targetAmount\":4000}");

        list().andExpect(jsonPath("$[0].remainingAmount").value(4000.0))
                .andExpect(jsonPath("$[0].monthlyAmount").value((Object) null));
    }

    @Test
    void criar_comDataSemAlvo_semFaltaNemValorPorMes() throws Exception {
        create("{\"name\":\"Viagem\",\"targetDate\":\"2027-06-30\"}");

        list().andExpect(jsonPath("$[0].targetDate").value("2027-06-30"))
                .andExpect(jsonPath("$[0].remainingAmount").value((Object) null))
                .andExpect(jsonPath("$[0].monthlyAmount").value((Object) null));
    }

    @ParameterizedTest
    @CsvSource(value = {
            "2026-10-14, null",     // vencida
            "2026-10-15, 900.0",    // hoje
            "2026-10-31, 900.0",    // mês atual
            "2026-11-01, 900.0",    // mês seguinte
            "2026-12-01, 450.0"
    }, nullValues = "null")
    void valorPorMes_conformePrazo(String targetDate, Double expected) throws Exception {
        create("{\"name\":\"PS5\",\"targetAmount\":900,\"targetDate\":\"" + targetDate + "\"}");

        list().andExpect(jsonPath("$[0].remainingAmount").value(900.0))
                .andExpect(jsonPath("$[0].monthlyAmount").value((Object) expected));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{}",
            "{\"name\":\"  \"}",
            "{\"name\":\"PS5\",\"targetAmount\":0}",
            "{\"name\":\"PS5\",\"targetAmount\":-1}",
            "{\"name\":\"PS5\",\"targetAmount\":0.001}"
    })
    void criarOuEditar_dadosInvalidos_retorna400(String body) throws Exception {
        String id = createNamed("Reserva");

        send(HttpMethod.POST, "/goals", body).andExpect(status().isBadRequest());
        send(HttpMethod.PUT, "/goals/" + id, body).andExpect(status().isBadRequest());
    }

    @Test
    void editar_substituiOsCampos() throws Exception {
        String id = create("{\"name\":\"PS5\",\"targetAmount\":4000,\"targetDate\":\"2027-06-30\"}");

        send(HttpMethod.PUT, "/goals/" + id, "{\"name\":\"PS6\",\"targetAmount\":5000}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("PS6"))
                .andExpect(jsonPath("$.targetAmount").value(5000.0))
                .andExpect(jsonPath("$.targetDate").value((Object) null));

        list().andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].name").value("PS6"));
    }

    @Test
    void excluir_removeECaixinhaNovaContinuaNoFim() throws Exception {
        String a = createNamed("A");
        String b = createNamed("B");
        createNamed("C");

        send(HttpMethod.DELETE, "/goals/" + a, "").andExpect(status().isNoContent());
        send(HttpMethod.DELETE, "/goals/" + b, "").andExpect(status().isNoContent());
        createNamed("D");

        list().andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].name").value("C"))
                .andExpect(jsonPath("$[1].name").value("D"));
    }

    @Test
    void editarOuExcluir_inexistente_retorna404() throws Exception {
        String url = "/goals/" + UUID.randomUUID();

        send(HttpMethod.PUT, url, "{\"name\":\"PS5\"}").andExpect(status().isNotFound());
        send(HttpMethod.DELETE, url, "").andExpect(status().isNotFound());
    }

    @Test
    void ordenar_listagemRespeitaAOrdemSalva() throws Exception {
        String a = createNamed("A");
        String b = createNamed("B");
        String c = createNamed("C");

        send(HttpMethod.PUT, "/goals/order", order(c, a, b)).andExpect(status().isNoContent());
        createNamed("D");

        list().andExpect(jsonPath("$[0].name").value("C"))
                .andExpect(jsonPath("$[1].name").value("A"))
                .andExpect(jsonPath("$[2].name").value("B"))
                .andExpect(jsonPath("$[3].name").value("D"));
    }

    @Test
    void ordenar_semExatamenteAsAtivas_retorna400SemAlterar() throws Exception {
        String a = createNamed("A");
        String b = createNamed("B");
        String unknown = UUID.randomUUID().toString();

        for (String body : new String[]{
                "{}", order(), order(b), order(b, b), order(b, a, a), order(b, unknown), order(b, a, unknown),
                "{\"goalIds\":[\"" + b + "\",null]}"}) {
            send(HttpMethod.PUT, "/goals/order", body).andExpect(status().isBadRequest());
        }

        list().andExpect(jsonPath("$[0].name").value("A"))
                .andExpect(jsonPath("$[1].name").value("B"));
    }

    private String order(String... ids) {
        return objectMapper.createObjectNode()
                .set("goalIds", objectMapper.valueToTree(ids))
                .toString();
    }

    // Pluggy isn't configured in this class: these cover manual assets on their own

    private String createAsset(String name, String value) throws Exception {
        String response = send(HttpMethod.POST, "/assets",
                "{\"name\":\"" + name + "\",\"type\":\"OUTRO\",\"currentValue\":" + value + "}")
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(response).get("id").asText();
    }

    private ResultActions link(String goalId, String... assetIds) throws Exception {
        var body = objectMapper.createObjectNode().put("goalId", goalId);
        body.set("assetIds", objectMapper.valueToTree(assetIds));
        return send(HttpMethod.PUT, "/assets/goal", body.toString());
    }

    // "STATUS goalId" of one asset, as the listing shows it
    private String goalOf(String assetId) throws Exception {
        String response = send(HttpMethod.GET, "/assets", "").andReturn().getResponse().getContentAsString();
        for (JsonNode asset : objectMapper.readTree(response)) {
            if (asset.get("id").asText().equals(assetId)) {
                return asset.get("goalStatus").asText() + " " + asset.get("goalId").asText();
            }
        }
        throw new AssertionError("asset not listed");
    }

    @Test
    void ligarTrocarEDispensar_variosAtivosDeUmaVez() throws Exception {
        String reserve = createNamed("Reserva");
        String ps5 = createNamed("PS5");
        String a = createAsset("A ficticio", "10");
        String b = createAsset("B ficticio", "20");

        link(reserve, a, b).andExpect(status().isNoContent());
        assertThat(goalOf(a)).isEqualTo("LINKED " + reserve);
        assertThat(goalOf(b)).isEqualTo("LINKED " + reserve);

        link(ps5, a).andExpect(status().isNoContent());
        assertThat(goalOf(a)).isEqualTo("LINKED " + ps5);
        assertThat(goalOf(b)).isEqualTo("LINKED " + reserve);

        link(null, a, b).andExpect(status().isNoContent());
        assertThat(goalOf(a)).isEqualTo("DISMISSED null");
        assertThat(goalOf(b)).isEqualTo("DISMISSED null");
    }

    @Test
    void ligar_idRepetidoNoPedido_eAceito() throws Exception {
        String reserve = createNamed("Reserva");
        String a = createAsset("A ficticio", "10");

        link(reserve, a, a).andExpect(status().isNoContent());

        assertThat(goalOf(a)).isEqualTo("LINKED " + reserve);
    }

    @Test
    void ligar_ativoOuCaixinhaInexistente_retorna404SemAlterarNada() throws Exception {
        String reserve = createNamed("Reserva");
        String a = createAsset("A ficticio", "10");
        String unknown = UUID.randomUUID().toString();

        link(reserve, a, unknown).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Ativo não encontrado. Atualize a página e tente novamente"));
        link(unknown, a).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Caixinha não encontrada"));

        assertThat(goalOf(a)).isEqualTo("PENDING null");
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"assetIds\":[]}", "{\"assetIds\":[null]}"})
    void ligar_listaVaziaOuComNulo_retorna400(String body) throws Exception {
        send(HttpMethod.PUT, "/assets/goal", body).andExpect(status().isBadRequest());
    }

    @Test
    void editarAtivoManual_mantemALigacao() throws Exception {
        String reserve = createNamed("Reserva");
        String a = createAsset("A ficticio", "10");
        link(reserve, a);

        send(HttpMethod.PUT, "/assets/" + a, "{\"name\":\"B ficticio\",\"type\":\"OUTRO\",\"currentValue\":15}")
                .andExpect(jsonPath("$.goalStatus").value("LINKED"))
                .andExpect(jsonPath("$.goalId").value(reserve));
    }

    @Test
    void excluirCaixinha_devolveOsAtivosAPending() throws Exception {
        String reserve = createNamed("Reserva");
        String a = createAsset("A ficticio", "10");
        link(reserve, a).andExpect(status().isNoContent());

        send(HttpMethod.DELETE, "/goals/" + reserve, "").andExpect(status().isNoContent());

        assertThat(goalOf(a)).isEqualTo("PENDING null");
    }

    @Test
    void guardado_somaOsAtivosLigadosEAtualizaFaltaEValorPorMes() throws Exception {
        String ps5 = create("{\"name\":\"PS5\",\"targetAmount\":1000,\"targetDate\":\"2026-12-01\"}");
        String reserve = createNamed("Reserva");
        String a = createAsset("A ficticio", "100.50");
        String b = createAsset("B ficticio", "199.50");
        createAsset("C ficticio", "999");
        link(ps5, a, b);

        list().andExpect(jsonPath("$[0].savedAmount").value(300.0))
                .andExpect(jsonPath("$[0].remainingAmount").value(700.0))
                .andExpect(jsonPath("$[0].monthlyAmount").value(350.0))
                .andExpect(jsonPath("$[1].savedAmount").value(0));
        send(HttpMethod.PUT, "/goals/" + ps5, "{\"name\":\"PS5\",\"targetAmount\":200}")
                .andExpect(jsonPath("$.savedAmount").value(300.0))
                .andExpect(jsonPath("$.remainingAmount").value(0))
                .andExpect(jsonPath("$.monthlyAmount").value((Object) null));
    }

    @Test
    void excluirAtivoManual_apagaALigacao() throws Exception {
        String a = createAsset("A ficticio", "10");
        link(createNamed("Reserva"), a).andExpect(status().isNoContent());

        send(HttpMethod.DELETE, "/assets/" + a, "").andExpect(status().isNoContent());

        // the only check through the table: an orphan link can't be seen through the API
        assertThat(goalLinkRepository.count()).isZero();
    }

    @ParameterizedTest
    @CsvSource({
            "PUT, /assets/goal",
            "GET, /goals",
            "POST, /goals",
            "PUT, /goals/00000000-0000-0000-0000-000000000000",
            "DELETE, /goals/00000000-0000-0000-0000-000000000000",
            "PUT, /goals/order"
    })
    void rotas_semToken_retornam403(String method, String url) throws Exception {
        mockMvc.perform(request(HttpMethod.valueOf(method), url))
                .andExpect(status().isForbidden());
    }
}
