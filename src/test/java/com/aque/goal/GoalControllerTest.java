package com.aque.goal;

import com.aque.BaseIntegrationTest;
import com.aque.asset.Asset;
import com.aque.asset.AssetRepository;
import com.aque.asset.AssetSource;
import com.aque.asset.AssetType;
import com.aque.category.Category;
import com.aque.category.CategoryRepository;
import com.aque.category.CategoryType;
import com.aque.transaction.Transaction;
import com.aque.transaction.TransactionRepository;
import com.aque.transaction.TransactionStatus;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.AfterEach;
import java.util.concurrent.atomic.AtomicBoolean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.mockito.stubbing.Answer;
import org.mockito.invocation.InvocationOnMock;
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

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mockingDetails;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@AutoConfigureMockMvc
class GoalControllerTest extends BaseIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoSpyBean
    private GoalRepository goalRepository;

    @Autowired
    private AssetRepository assetRepository;

    @MockitoSpyBean
    private GoalLinkRepository goalLinkRepository;

    @Autowired
    private GoalService goalService;

    @Autowired
    private TransactionRepository transactionRepository;

    @Autowired
    private CategoryRepository categoryRepository;

    private final List<Category> categories = new ArrayList<>();

    @MockitoBean
    private Clock clock;

    @BeforeEach
    void setup() {
        assetRepository.deleteAll();
        goalLinkRepository.deleteAll();
        goalRepository.deleteAll();
        transactionRepository.deleteAll();
        // 2026-10-15 em America/Sao_Paulo (ainda dia 16 em UTC)
        when(clock.instant()).thenReturn(Instant.parse("2026-10-16T01:00:00Z"));
        when(clock.getZone()).thenReturn(ZoneId.of("America/Sao_Paulo"));
    }

    // other test classes delete all categories and don't expect leftover transactions
    @AfterEach
    void removeTransactions() {
        transactionRepository.deleteAll();
        categoryRepository.deleteAll(categories);
        categories.clear();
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

    @ParameterizedTest
    @ValueSource(strings = {
            "{\"name\":\"PS5\",\"targetDate\":\"+999999999-12-31\"}",
            "{\"name\":\"PS5\",\"targetDate\":\"-9999-12-31\"}",
            "{\"name\":\"PS5\",\"targetDate\":\"1899-12-31\"}",
            "{\"name\":\"PS5\",\"targetDate\":\"3000-01-01\"}",
            "{\"name\":\"PS\\u00005\"}",
            "{\"name\":\"PS\\n5\"}",
            "{\"name\":\"PS\\u00855\"}"
    })
    void criarOuEditar_dataAbsurdaOuCaractereDeControle_retorna400(String body) throws Exception {
        String id = createNamed("Reserva");

        send(HttpMethod.POST, "/goals", body).andExpect(status().isBadRequest());
        send(HttpMethod.PUT, "/goals/" + id, body).andExpect(status().isBadRequest());
    }

    @ParameterizedTest
    @ValueSource(strings = {"1900-01-01", "2020-05-10", "2999-12-31"})
    void criar_comDataNosLimitesOuPassada_eAceito(String targetDate) throws Exception {
        create("{\"name\":\"Viagem ✈️ à praia\",\"targetDate\":\"" + targetDate + "\"}");
    }

    @Test
    void criarOuEditar_nomeOuAlvoAlemDoTamanho_retorna400() throws Exception {
        String id = createNamed("Reserva");

        for (String body : new String[]{
                "{\"name\":\"" + "a".repeat(101) + "\"}",
                "{\"name\":\"PS5\",\"targetAmount\":10000000000000}"}) {
            send(HttpMethod.POST, "/goals", body).andExpect(status().isBadRequest());
            send(HttpMethod.PUT, "/goals/" + id, body).andExpect(status().isBadRequest());
        }
        create("{\"name\":\"" + "a".repeat(100) + "\",\"targetAmount\":9999999999999.99}");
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

    // the Pluggy id has no unique constraint: two rows can share one link
    @Test
    void ligar_doisAtivosComOMesmoExternalId_ligaOsDois() throws Exception {
        String reserve = createNamed("Reserva");
        String a = syncedAsset("10", null, null);
        String b = syncedAsset("20", null, null);
        Asset second = assetRepository.findById(UUID.fromString(b)).orElseThrow();
        second.setExternalId(assetRepository.findById(UUID.fromString(a)).orElseThrow().getExternalId());
        assetRepository.save(second);

        link(reserve, a, b).andExpect(status().isNoContent());

        assertThat(goalOf(a)).isEqualTo("LINKED " + reserve);
        assertThat(goalOf(b)).isEqualTo("LINKED " + reserve);
        list().andExpect(jsonPath("$[0].savedAmount").value(30.0));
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

    private void transaction(CategoryType type, int year, int month, TransactionStatus status,
                             String expected, String paid) {
        Category category = new Category();
        category.setName("Ficticia " + categories.size());
        category.setType(type);
        categories.add(categoryRepository.save(category));

        Transaction transaction = new Transaction();
        transaction.setDescription("Lancamento ficticio");
        transaction.setCategory(category);
        transaction.setType(type);
        transaction.setReferenceYear(year);
        transaction.setReferenceMonth(month);
        transaction.setStatus(status);
        transaction.setAmountExpected(new BigDecimal(expected));
        transaction.setAmountPaid(paid == null ? null : new BigDecimal(paid));
        transactionRepository.save(transaction);
    }

    // only synced assets carry purchase date and original value
    private String syncedAsset(String currentValue, String originalValue, String purchaseDate) {
        Asset asset = new Asset();
        asset.setName("Investimento ficticio");
        asset.setType(AssetType.OUTRO);
        asset.setSource(AssetSource.PLUGGY);
        asset.setExternalId(UUID.randomUUID().toString());
        asset.setCurrentValue(new BigDecimal(currentValue));
        asset.setOriginalValue(originalValue == null ? null : new BigDecimal(originalValue));
        asset.setPurchaseDate(purchaseDate == null ? null : LocalDate.parse(purchaseDate));
        return assetRepository.save(asset).getId().toString();
    }

    private ResultActions availability() throws Exception {
        return send(HttpMethod.GET, "/goals/availability", "").andExpect(status().isOk());
    }

    @Test
    void disponivel_descontaOGuardadoEAsPendentesDoQueSobrou() throws Exception {
        transaction(CategoryType.RECEITA, 2026, 10, TransactionStatus.PAGO, "5000", "3000.50");
        transaction(CategoryType.RECEITA, 2026, 10, TransactionStatus.PENDENTE, "900", null);
        transaction(CategoryType.DESPESA, 2026, 10, TransactionStatus.PAGO, "1500", "1400.50");
        transaction(CategoryType.DESPESA, 2026, 10, TransactionStatus.PENDENTE, "500", null);
        // other months don't count
        transaction(CategoryType.RECEITA, 2026, 9, TransactionStatus.PAGO, "10", "10");
        transaction(CategoryType.DESPESA, 2025, 10, TransactionStatus.PENDENTE, "20", null);
        link(createNamed("Reserva"), syncedAsset("750", "700", "2026-10-01"));

        availability()
                .andExpect(jsonPath("$.year").value(2026))
                .andExpect(jsonPath("$.month").value(10))
                .andExpect(jsonPath("$.leftover").value(1600.0))
                .andExpect(jsonPath("$.saved").value(700.0))
                .andExpect(jsonPath("$.pendingExpenses").value(500.0))
                .andExpect(jsonPath("$.available").value(400.0));
    }

    @Test
    void disponivel_mesSemNada_respondeZeros() throws Exception {
        availability()
                .andExpect(jsonPath("$.leftover").value(0))
                .andExpect(jsonPath("$.saved").value(0))
                .andExpect(jsonPath("$.pendingExpenses").value(0))
                .andExpect(jsonPath("$.available").value(0));
    }

    @Test
    void disponivel_podeSerNegativo() throws Exception {
        transaction(CategoryType.DESPESA, 2026, 10, TransactionStatus.PAGO, "100", "100");
        transaction(CategoryType.DESPESA, 2026, 10, TransactionStatus.PENDENTE, "50", null);

        availability()
                .andExpect(jsonPath("$.leftover").value(-100.0))
                .andExpect(jsonPath("$.available").value(-150.0));
    }

    @Test
    void disponivel_guardadoContaSoLigadosCompradosNoMes() throws Exception {
        String reserve = createNamed("Reserva");
        link(reserve,
                syncedAsset("110", "100", "2026-10-01"),
                syncedAsset("20", null, "2026-10-31"),    // no original value: current one
                syncedAsset("1000", "1000", "2026-09-30"),
                syncedAsset("2000", "2000", "2025-10-15"),
                syncedAsset("3000", "3000", "2026-11-01"),
                syncedAsset("4000", "4000", null),
                createAsset("Manual ficticio", "5000"));
        link(null, syncedAsset("6000", "6000", "2026-10-10"));
        syncedAsset("7000", "7000", "2026-10-10");        // pending

        availability()
                .andExpect(jsonPath("$.saved").value(120.0))
                .andExpect(jsonPath("$.available").value(-120.0));
    }

    @Test
    void disponivel_mesCorrenteEOdeSaoPaulo() throws Exception {
        // already November in UTC, still 31 October in Sao Paulo
        when(clock.instant()).thenReturn(Instant.parse("2026-11-01T01:00:00Z"));
        transaction(CategoryType.RECEITA, 2026, 10, TransactionStatus.PAGO, "100", "100");
        transaction(CategoryType.RECEITA, 2026, 11, TransactionStatus.PAGO, "999", "999");

        availability()
                .andExpect(jsonPath("$.month").value(10))
                .andExpect(jsonPath("$.leftover").value(100.0));
    }

    private ResultActions complete(String goalId) throws Exception {
        return send(HttpMethod.POST, "/goals/" + goalId + "/complete", "");
    }

    @Test
    void concluir_gravaADataEDevolveOsAtivosAPending() throws Exception {
        String ps5 = create("{\"name\":\"PS5\",\"targetAmount\":1000}");
        String reserve = createNamed("Reserva");
        String a = createAsset("A ficticio", "100");
        String b = createAsset("B ficticio", "200");
        link(ps5, a);
        link(reserve, b);

        complete(ps5).andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(ps5))
                // the clock says 15 October in Sao Paulo, 16 in UTC
                .andExpect(jsonPath("$.completedAt").value("2026-10-15"))
                .andExpect(jsonPath("$.savedAmount").value(0))
                .andExpect(jsonPath("$.remainingAmount").value(1000.0));

        assertThat(goalOf(a)).isEqualTo("PENDING null");
        assertThat(goalOf(b)).isEqualTo("LINKED " + reserve);
        assertThat(transactionRepository.count()).isZero();
    }

    @Test
    void concluida_naoPodeSerEditadaConcluidaDeNovoNemReceberAtivos() throws Exception {
        String ps5 = createNamed("PS5");
        String reserve = createNamed("Reserva");
        String a = createAsset("A ficticio", "100");
        link(reserve, a);
        complete(ps5).andExpect(status().isOk());
        when(clock.instant()).thenReturn(Instant.parse("2026-11-20T12:00:00Z"));

        String message = "Caixinha já concluída";
        send(HttpMethod.PUT, "/goals/" + ps5, "{\"name\":\"PS6\"}")
                .andExpect(status().isConflict()).andExpect(jsonPath("$.message").value(message));
        complete(ps5).andExpect(status().isConflict()).andExpect(jsonPath("$.message").value(message));
        link(ps5, a).andExpect(status().isConflict()).andExpect(jsonPath("$.message").value(message));

        assertThat(goalOf(a)).isEqualTo("LINKED " + reserve);
        list().andExpect(jsonPath("$[1].name").value("PS5"))
                .andExpect(jsonPath("$[1].completedAt").value("2026-10-15"));
    }

    @Test
    void listar_ativasPorOrdemDepoisConcluidasDaMaisRecenteParaAMaisAntiga() throws Exception {
        String a = createNamed("A");
        String b = createNamed("B");
        String c = createNamed("C");
        String d = createNamed("D");

        complete(c).andExpect(status().isOk());
        when(clock.instant()).thenReturn(Instant.parse("2026-11-20T12:00:00Z"));
        complete(a).andExpect(status().isOk());
        send(HttpMethod.PUT, "/goals/order", order(d, b)).andExpect(status().isNoContent());

        list().andExpect(jsonPath("$[0].name").value("D"))
                .andExpect(jsonPath("$[1].name").value("B"))
                .andExpect(jsonPath("$[2].name").value("A"))
                .andExpect(jsonPath("$[3].name").value("C"));
        send(HttpMethod.PUT, "/goals/order", order(d, b, a)).andExpect(status().isBadRequest());
    }

    @Test
    void listar_concluidasNoMesmoDia_aUltimaConcluidaVemPrimeiro() throws Exception {
        String a = createNamed("A");
        String b = createNamed("B");

        complete(a).andExpect(status().isOk());
        when(clock.instant()).thenReturn(Instant.parse("2026-10-16T02:00:00Z"));
        complete(b).andExpect(status().isOk());

        list().andExpect(jsonPath("$[0].name").value("B"))
                .andExpect(jsonPath("$[0].completedAt").value("2026-10-15"))
                .andExpect(jsonPath("$[1].name").value("A"));
    }

    @Test
    void excluir_caixinhaConcluida_eAceito() throws Exception {
        String ps5 = createNamed("PS5");
        complete(ps5).andExpect(status().isOk());

        send(HttpMethod.DELETE, "/goals/" + ps5, "").andExpect(status().isNoContent());

        list().andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void concluir_inexistente_retorna404() throws Exception {
        complete(UUID.randomUUID().toString()).andExpect(status().isNotFound());
    }

    // The "other request" runs and commits, once, while the request under test is stopped right
    // before or right after a repository call: a deterministic overlap, no sleeps. It needs its own
    // thread: on this one it would share the EntityManager that open-in-view binds to the request.

    private void commitInBetween(Runnable other) {
        CompletableFuture.runAsync(other).orTimeout(10, TimeUnit.SECONDS).join();
    }

    // the spy of a repository proxy delegates through its default answer
    private static Object real(Object spy, InvocationOnMock invocation) throws Throwable {
        return mockingDetails(spy).getMockCreationSettings().getDefaultAnswer().answer(invocation);
    }

    private <T> Answer<Object> before(T spy, Runnable other) {
        AtomicBoolean done = new AtomicBoolean();
        return invocation -> {
            if (done.compareAndSet(false, true)) {
                commitInBetween(other);
            }
            return real(spy, invocation);
        };
    }

    private <T> Answer<Object> after(T spy, Runnable other) {
        AtomicBoolean done = new AtomicBoolean();
        return invocation -> {
            boolean first = done.compareAndSet(false, true);
            Object result = real(spy, invocation);
            if (first) {
                commitInBetween(other);
            }
            return result;
        };
    }

    @Test
    void editar_duranteAConclusao_naoReabreACaixinha() throws Exception {
        String ps5 = createNamed("PS5");
        doAnswer(before(goalRepository, () -> goalService.complete(UUID.fromString(ps5))))
                .when(goalRepository).save(any());

        send(HttpMethod.PUT, "/goals/" + ps5, "{\"name\":\"PS6\"}").andExpect(status().isOk());

        list().andExpect(jsonPath("$[0].name").value("PS6"))
                .andExpect(jsonPath("$[0].completedAt").value("2026-10-15"));
    }

    @Test
    void ordenar_duranteAConclusao_naoReabreACaixinha() throws Exception {
        String a = createNamed("A");
        String b = createNamed("B");
        doAnswer(after(goalRepository, () -> goalService.complete(UUID.fromString(a))))
                .when(goalRepository).findByCompletedAtIsNull();

        send(HttpMethod.PUT, "/goals/order", order(b, a)).andExpect(status().isNoContent());

        list().andExpect(jsonPath("$[1].name").value("A"))
                .andExpect(jsonPath("$[1].completedAt").value("2026-10-15"));
    }

    private void expectConflict(ResultActions result) throws Exception {
        result.andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.message")
                        .value("Os dados mudaram enquanto você editava. Atualize a página e tente novamente"));
    }

    @Test
    void ligar_duranteAExclusaoDaCaixinha_retorna409() throws Exception {
        String ps5 = createNamed("PS5");
        String a = createAsset("A ficticio", "10");
        doAnswer(after(goalLinkRepository, () -> goalService.delete(UUID.fromString(ps5))))
                .when(goalLinkRepository).saveAll(any());

        expectConflict(link(ps5, a));
    }

    @Test
    void ligar_oMesmoAtivoNovoDuasVezesAoMesmoTempo_retorna409() throws Exception {
        String ps5 = createNamed("PS5");
        String a = createAsset("A ficticio", "10");
        doAnswer(after(goalLinkRepository, () -> goalLinkRepository.save(new GoalLink(a, null))))
                .when(goalLinkRepository).saveAll(any());

        expectConflict(link(ps5, a));
    }

    @Test
    void editar_duranteAExclusao_retorna409() throws Exception {
        String ps5 = createNamed("PS5");
        doAnswer(before(goalRepository, () -> goalService.delete(UUID.fromString(ps5))))
                .when(goalRepository).save(any());

        expectConflict(send(HttpMethod.PUT, "/goals/" + ps5, "{\"name\":\"PS6\"}"));
    }

    @Test
    void concluir_duasVezesAoMesmoTempo_retorna409() throws Exception {
        String ps5 = createNamed("PS5");
        link(ps5, createAsset("A ficticio", "10"));
        doAnswer(after(goalLinkRepository, () -> goalService.complete(UUID.fromString(ps5))))
                .when(goalLinkRepository).deleteByGoalId(any());

        expectConflict(complete(ps5));
    }

    @ParameterizedTest
    @CsvSource({
            "POST, /goals/00000000-0000-0000-0000-000000000000/complete",
            "GET, /goals/availability",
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
