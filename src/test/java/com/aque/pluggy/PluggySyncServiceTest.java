package com.aque.pluggy;

import com.aque.BaseIntegrationTest;
import com.aque.asset.Asset;
import com.aque.asset.AssetRepository;
import com.aque.asset.AssetSource;
import com.aque.asset.AssetType;
import com.aque.asset.dto.response.AssetSyncResponse;
import com.aque.asset.dto.response.ConnectionSyncResult;
import com.aque.goal.GoalLinkRepository;
import com.aque.goal.GoalRepository;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.http.MediaType;
import com.aque.person.Person;
import com.aque.person.PersonRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.hamcrest.Matchers.matchesPattern;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@AutoConfigureMockMvc
@TestPropertySource(properties = {
        "app.pluggy.client-id=client-id-ficticio",
        "app.pluggy.client-secret=segredo-ficticio",
        "app.pluggy.item-ids=Banco Alfa=item-alfa:Ana,Banco Beta=item-beta"
})
class PluggySyncServiceTest extends BaseIntegrationTest {

    private static final String ITEM_ALFA = "item-alfa";
    private static final String ITEM_BETA = "item-beta";
    private static final String DATE_TIME_PATTERN = "\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}";

    @MockitoBean
    private PluggyClient pluggyClient;

    @Autowired
    private PluggySyncService syncService;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private AssetRepository assetRepository;

    @Autowired
    private PersonRepository personRepository;

    @Autowired
    private PluggyConnectionRepository connectionRepository;

    @Autowired
    private GoalRepository goalRepository;

    @Autowired
    private GoalLinkRepository goalLinkRepository;

    private final String today = LocalDate.now(ZoneId.of("America/Sao_Paulo")) + "T00:00:00.000Z";

    @BeforeEach
    void setup() {
        assetRepository.deleteAll();
        goalLinkRepository.deleteAll();
        goalRepository.deleteAll();
        connectionRepository.deleteAll();
        personRepository.deleteAll();

        Person ana = new Person();
        ana.setName("ana");
        personRepository.save(ana);

        stubAlfa(List.of(investment("inv-1", "CDB FICTICIO", "100.00"), investment("inv-2", "LCI FICTICIA", "200.00")));
        stubBeta(List.of(investment("inv-3", "FII FICTICIO", "50.00")));
    }

    @Test
    void sincronizar_duasVezesComMesmaResposta_mantemContagemETotal() {
        syncService.sync();
        long count = assetRepository.count();
        BigDecimal total = assetRepository.sumCurrentValue();

        syncService.sync();

        assertThat(assetRepository.count()).isEqualTo(count).isEqualTo(4);
        assertThat(assetRepository.sumCurrentValue()).isEqualByComparingTo(total).isEqualByComparingTo("430.00");
    }

    @Test
    void sincronizar_duasVezes_mantemOExternalIdEAtualizaOValor() {
        syncService.sync();
        stubAlfa(List.of(investment("inv-1", "CDB FICTICIO", "101.00"), investment("inv-2", "CDB FICTICIO", "200.00")));

        syncService.sync();

        assertThat(assetRepository.findAll())
                .filteredOn(asset -> ITEM_ALFA.equals(asset.getPluggyItemId()))
                .extracting(Asset::getExternalId, asset -> asset.getCurrentValue().toPlainString())
                .containsExactlyInAnyOrder(tuple("inv-1", "101.00"), tuple("inv-2", "200.00"), tuple("acc-1", "80.00"));
    }

    @Test
    void sincronizar_comUmaPosicaoAMenos_removeAPosicao() {
        syncService.sync();
        stubAlfa(List.of(investment("inv-1", "CDB FICTICIO", "100.00")));

        syncService.sync();

        assertThat(assetRepository.findAll()).extracting(Asset::getName)
                .containsExactlyInAnyOrder("CDB FICTICIO", "Conta corrente Banco Alfa", "FII FICTICIO");
    }

    @Test
    void sincronizar_comAtivoManual_mantemManualIntacto() {
        Asset manual = new Asset();
        manual.setName("Apartamento ficticio");
        manual.setType(AssetType.IMOVEL);
        manual.setCurrentValue(new BigDecimal("999.99"));
        manual.setSource(AssetSource.MANUAL);
        assetRepository.save(manual);

        syncService.sync();
        syncService.sync();

        Asset reloaded = assetRepository.findById(manual.getId()).orElseThrow();
        assertThat(reloaded.getName()).isEqualTo("Apartamento ficticio");
        assertThat(reloaded.getCurrentValue()).isEqualByComparingTo("999.99");
        assertThat(reloaded.getExternalId()).isNull();
        assertThat(reloaded.getOriginalValue()).isNull();
    }

    @Test
    void sincronizar_segundaConexaoFalhando_atualizaPrimeiraEPreservaASegunda() {
        syncService.sync();
        LocalDateTime previousSuccess = LocalDateTime.of(2026, 1, 1, 7, 0);
        PluggyConnection beta = connectionRepository.findById(ITEM_BETA).orElseThrow();
        beta.setLastSuccessAt(previousSuccess);
        connectionRepository.save(beta);

        stubAlfa(List.of(investment("inv-1", "CDB FICTICIO", "150.00")));
        when(pluggyClient.fetchInvestments(ITEM_BETA)).thenThrow(new PluggyException("USER_AUTHORIZATION_EXPIRED"));

        AssetSyncResponse response = syncService.sync();

        assertThat(response.connections()).extracting(ConnectionSyncResult::status)
                .containsExactly(ConnectionSyncResult.Status.SUCCESS, ConnectionSyncResult.Status.FAILED);
        assertThat(response.connections()).extracting(ConnectionSyncResult::error)
                .containsExactly(null, "USER_AUTHORIZATION_EXPIRED");
        ConnectionSyncResult failed = response.connections().get(1);
        assertThat(failed.imported()).isZero();
        assertThat(failed.totalValue()).isEqualByComparingTo("0");
        assertThat(failed.ignored()).isEmpty();

        assertThat(namesOf(ITEM_ALFA)).containsExactlyInAnyOrder("CDB FICTICIO", "Conta corrente Banco Alfa");
        assertThat(namesOf(ITEM_BETA)).containsExactly("FII FICTICIO");

        PluggyConnection reloaded = connectionRepository.findById(ITEM_BETA).orElseThrow();
        assertThat(reloaded.getLastError()).isEqualTo("USER_AUTHORIZATION_EXPIRED");
        assertThat(reloaded.getLastSuccessAt()).isEqualTo(previousSuccess);
        assertThat(reloaded.getLastAttemptAt()).isAfter(previousSuccess);
    }

    @Test
    void sincronizar_falhaDepoisDoDeleteNaTransacao_mantemAtivosAnterioresERegistraErro() {
        syncService.sync();
        // name é VARCHAR(255): o insert falha depois do delete, dentro da mesma transação
        stubAlfa(List.of(investment("inv-1", "X".repeat(256), "100.00")));

        AssetSyncResponse response = syncService.sync();

        assertThat(response.connections().getFirst().status()).isEqualTo(ConnectionSyncResult.Status.FAILED);
        assertThat(response.connections().getFirst().error()).isEqualTo("UNEXPECTED_ERROR");
        assertThat(namesOf(ITEM_ALFA))
                .containsExactlyInAnyOrder("CDB FICTICIO", "LCI FICTICIA", "Conta corrente Banco Alfa");
        assertThat(connectionRepository.findById(ITEM_ALFA).orElseThrow().getLastError()).isEqualTo("UNEXPECTED_ERROR");
        assertThat(response.connections().get(1).status()).isEqualTo(ConnectionSyncResult.Status.SUCCESS);
    }

    @Test
    void sincronizar_pessoaDaConfiguracaoInexistente_falhaComPersonNotFound() {
        personRepository.deleteAll();

        AssetSyncResponse response = syncService.sync();

        ConnectionSyncResult alfa = response.connections().getFirst();
        assertThat(alfa.status()).isEqualTo(ConnectionSyncResult.Status.FAILED);
        assertThat(alfa.error()).isEqualTo("PERSON_NOT_FOUND");
        assertThat(namesOf(ITEM_ALFA)).isEmpty();
        assertThat(response.connections().get(1).status()).isEqualTo(ConnectionSyncResult.Status.SUCCESS);
    }

    @Test
    void postSync_respostaSegueOContrato() throws Exception {
        mockMvc.perform(post("/assets/sync").header("Authorization", token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.syncedAt").value(matchesPattern(DATE_TIME_PATTERN)))
                .andExpect(jsonPath("$.connections.length()").value(2))
                .andExpect(jsonPath("$.connections[0].institution").value("Banco Alfa"))
                .andExpect(jsonPath("$.connections[0].status").value("SUCCESS"))
                .andExpect(jsonPath("$.connections[0].imported").value(3))
                .andExpect(jsonPath("$.connections[0].totalValue").value(380.00))
                .andExpect(jsonPath("$.connections[0].ignored.length()").value(2))
                .andExpect(jsonPath("$.connections[0].ignored[0].name").value("CDB RESGATADO"))
                .andExpect(jsonPath("$.connections[0].ignored[0].reason").value("WITHDRAWN"))
                .andExpect(jsonPath("$.connections[0].ignored[1].name").value("Cartao ficticio"))
                .andExpect(jsonPath("$.connections[0].ignored[1].reason").value("CREDIT_ACCOUNT"))
                .andExpect(jsonPath("$.connections[0].error").isEmpty())
                .andExpect(jsonPath("$.connections[1].institution").value("Banco Beta"))
                .andExpect(jsonPath("$.connections[1].imported").value(1))
                .andExpect(jsonPath("$.connections[1].totalValue").value(50.00));

        mockMvc.perform(get("/assets?personId=" + personRepository.findAll().getFirst().getId())
                        .header("Authorization", token))
                .andExpect(jsonPath("$.length()").value(3))
                .andExpect(jsonPath("$[0].source").value("PLUGGY"))
                .andExpect(jsonPath("$[0].externalId").doesNotHaveJsonPath())
                .andExpect(jsonPath("$[0].originalValue").doesNotHaveJsonPath())
                .andExpect(jsonPath("$[0].institution").value("Banco Alfa"));
    }

    @Test
    void postSync_sincronizacaoJaEmAndamento_retorna409() throws Exception {
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        when(pluggyClient.fetchInvestments(ITEM_ALFA)).thenAnswer(inv -> {
            started.countDown();
            release.await(10, TimeUnit.SECONDS);
            return List.of();
        });
        CompletableFuture<AssetSyncResponse> first = CompletableFuture.supplyAsync(syncService::sync);

        try {
            assertThat(started.await(10, TimeUnit.SECONDS)).isTrue();
            mockMvc.perform(post("/assets/sync").header("Authorization", token))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.status").value(409))
                    .andExpect(jsonPath("$.message").value("Sincronização já em andamento"));
        } finally {
            release.countDown();
        }
        assertThat(first.get(10, TimeUnit.SECONDS).connections()).hasSize(2);
    }

    @Test
    void getConnections_nuncaSincronizadas_trazConexoesDaConfiguracaoComCamposNulos() throws Exception {
        mockMvc.perform(get("/assets/connections").header("Authorization", token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].institution").value("Banco Alfa"))
                .andExpect(jsonPath("$[0].lastAttemptAt").isEmpty())
                .andExpect(jsonPath("$[0].lastSuccessAt").isEmpty())
                .andExpect(jsonPath("$[0].lastError").isEmpty())
                .andExpect(jsonPath("$[1].institution").value("Banco Beta"));
    }

    @Test
    void getConnections_falhaSeguidaDeSucesso_limpaLastError() throws Exception {
        when(pluggyClient.fetchInvestments(ITEM_BETA)).thenThrow(new PluggyException("PLUGGY_UNAVAILABLE"));
        syncService.sync();

        mockMvc.perform(get("/assets/connections").header("Authorization", token))
                .andExpect(jsonPath("$[1].lastError").value("PLUGGY_UNAVAILABLE"))
                .andExpect(jsonPath("$[1].lastAttemptAt").value(matchesPattern(DATE_TIME_PATTERN)))
                .andExpect(jsonPath("$[1].lastSuccessAt").isEmpty())
                .andExpect(jsonPath("$[0].lastError").isEmpty())
                .andExpect(jsonPath("$[0].lastSuccessAt").value(matchesPattern(DATE_TIME_PATTERN)));

        stubBeta(List.of(investment("inv-3", "FII FICTICIO", "50.00")));
        syncService.sync();

        mockMvc.perform(get("/assets/connections").header("Authorization", token))
                .andExpect(jsonPath("$[1].lastError").isEmpty())
                .andExpect(jsonPath("$[1].lastSuccessAt").value(matchesPattern(DATE_TIME_PATTERN)));
    }

    @Test
    void ligacaoEDispensa_sobrevivemADuasSincronizacoes() throws Exception {
        sync();
        String reserve = createGoal("Reserva");
        link(reserve, assetId("CDB FICTICIO"));
        link(null, assetId("LCI FICTICIA"));

        stubAlfa(List.of(investment("inv-1", "CDB FICTICIO", "110.00"), investment("inv-2", "LCI FICTICIA", "200.00"),
                investment("inv-4", "LCA FICTICIA", "5.00")));
        sync();
        sync();

        assertThat(goalOf("CDB FICTICIO")).isEqualTo("LINKED " + reserve);
        assertThat(goalOf("LCI FICTICIA")).isEqualTo("DISMISSED null");
        assertThat(goalOf("LCA FICTICIA")).isEqualTo("PENDING null");
        mockMvc.perform(get("/goals").header("Authorization", token))
                .andExpect(jsonPath("$[0].savedAmount").value(110.0));
    }

    @Test
    void investimentosComMesmoNome_ficamEmCaixinhasDiferentes() throws Exception {
        stubAlfa(List.of(investment("inv-1", "CDB FICTICIO", "100.00"), investment("inv-2", "CDB FICTICIO", "200.00")));
        sync();
        String reserve = createGoal("Reserva");
        String ps5 = createGoal("PS5");
        link(reserve, assetIdByValue("100.00"));
        link(ps5, assetIdByValue("200.00"));
        sync();

        assertThat(goalOf(assetIdByValue("100.00"))).isEqualTo("LINKED " + reserve);
        assertThat(goalOf(assetIdByValue("200.00"))).isEqualTo("LINKED " + ps5);
    }

    @Test
    void investimentoQueSomeEVolta_reapareceNaMesmaCaixinha() throws Exception {
        sync();
        String reserve = createGoal("Reserva");
        link(reserve, assetId("CDB FICTICIO"));

        stubAlfa(List.of());
        sync();
        stubAlfa(List.of(investment("inv-1", "CDB FICTICIO", "100.00")));
        sync();

        assertThat(goalOf("CDB FICTICIO")).isEqualTo("LINKED " + reserve);
    }

    @Test
    void investimentoQueSomeDoSync_zeraOGuardado() throws Exception {
        sync();
        link(createGoal("Reserva"), assetId("CDB FICTICIO"));

        stubAlfa(List.of());
        sync();

        mockMvc.perform(get("/goals").header("Authorization", token))
                .andExpect(jsonPath("$[0].savedAmount").value(0));
    }

    @Test
    void concluirOuExcluirCaixinha_devolveAtivoDaPluggyAPending() throws Exception {
        sync();
        String ps5 = createGoal("PS5");
        String reserve = createGoal("Reserva");
        link(ps5, assetId("CDB FICTICIO"));
        link(reserve, assetId("LCI FICTICIA"));

        mockMvc.perform(post("/goals/" + ps5 + "/complete").header("Authorization", token))
                .andExpect(status().isOk());
        mockMvc.perform(delete("/goals/" + reserve).header("Authorization", token))
                .andExpect(status().isNoContent());

        assertThat(goalOf("CDB FICTICIO")).isEqualTo("PENDING null");
        assertThat(goalOf("LCI FICTICIA")).isEqualTo("PENDING null");
    }

    private void sync() throws Exception {
        mockMvc.perform(post("/assets/sync").header("Authorization", token)).andExpect(status().isOk());
    }

    private String createGoal(String name) throws Exception {
        String response = mockMvc.perform(post("/goals").header("Authorization", token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"" + name + "\"}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(response).get("id").asText();
    }

    private void link(String goalId, String assetId) throws Exception {
        var body = objectMapper.createObjectNode().put("goalId", goalId);
        body.set("assetIds", objectMapper.valueToTree(List.of(assetId)));
        mockMvc.perform(put("/assets/goal").header("Authorization", token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body.toString()))
                .andExpect(status().isNoContent());
    }

    private JsonNode listedAsset(String field, String value) throws Exception {
        String response = mockMvc.perform(get("/assets").header("Authorization", token))
                .andReturn().getResponse().getContentAsString();
        for (JsonNode asset : objectMapper.readTree(response)) {
            if (asset.get(field).asText().equals(value)) {
                return asset;
            }
        }
        throw new AssertionError("asset not listed");
    }

    private String assetId(String name) throws Exception {
        return listedAsset("name", name).get("id").asText();
    }

    private String assetIdByValue(String value) throws Exception {
        // Jackson reads 100.00 back as "100.0"
        return listedAsset("currentValue", String.valueOf(Double.parseDouble(value))).get("id").asText();
    }

    private String goalOf(String nameOrId) throws Exception {
        JsonNode asset = nameOrId.matches("[0-9a-f-]{36}")
                ? listedAsset("id", nameOrId)
                : listedAsset("name", nameOrId);
        return asset.get("goalStatus").asText() + " " + asset.get("goalId").asText();
    }

    private void stubAlfa(List<PluggyInvestment> investments) {
        List<PluggyInvestment> withWithdrawn = new ArrayList<>(investments);
        withWithdrawn.add(new PluggyInvestment("inv-9", "CDB RESGATADO", null, "FIXED_INCOME", "CDB",
                new BigDecimal("10.00"), null, "TOTAL_WITHDRAWAL", today, null, null));
        doReturn(withWithdrawn).when(pluggyClient).fetchInvestments(ITEM_ALFA);
        when(pluggyClient.fetchAccounts(ITEM_ALFA)).thenReturn(List.of(
                new PluggyAccount("acc-1", "BANK", "CHECKING_ACCOUNT", "Conta ficticia", new BigDecimal("80.00")),
                new PluggyAccount("acc-2", "CREDIT", "CREDIT_CARD", "Cartao ficticio", new BigDecimal("-30.00"))));
    }

    private void stubBeta(List<PluggyInvestment> investments) {
        doReturn(investments).when(pluggyClient).fetchInvestments(ITEM_BETA);
        doReturn(List.of()).when(pluggyClient).fetchAccounts(ITEM_BETA);
    }

    private PluggyInvestment investment(String id, String name, String balance) {
        return new PluggyInvestment(id, name, null, "FIXED_INCOME", "CDB", new BigDecimal(balance), null,
                "ACTIVE", today, null, null);
    }

    private List<String> namesOf(String itemId) {
        return assetRepository.findAll().stream()
                .filter(asset -> itemId.equals(asset.getPluggyItemId()))
                .map(Asset::getName)
                .toList();
    }
}
