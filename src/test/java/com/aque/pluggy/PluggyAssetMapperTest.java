package com.aque.pluggy;

import com.aque.asset.Asset;
import com.aque.asset.AssetSource;
import com.aque.asset.AssetType;
import com.aque.asset.dto.response.IgnoredPosition;
import com.aque.person.Person;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class PluggyAssetMapperTest {

    private static final LocalDate SYNC_DATE = LocalDate.of(2026, 3, 31);
    private static final String ITEM_ID = "11111111-1111-1111-1111-111111111111";
    private static final PluggyConnectionConfig CONNECTION =
            new PluggyConnectionConfig("Banco Ficticio", ITEM_ID, "Ana");

    private final Person person = person();

    @Test
    void map_equityRealEstateFund_viraFundo() {
        assertThat(typeOf("EQUITY", "REAL_ESTATE_FUND")).isEqualTo(AssetType.FUNDO);
    }

    @Test
    void map_equityStock_viraAcao() {
        assertThat(typeOf("EQUITY", "STOCK")).isEqualTo(AssetType.ACAO);
    }

    @Test
    void map_etf_viraAcao() {
        assertThat(typeOf("ETF", null)).isEqualTo(AssetType.ACAO);
    }

    @Test
    void map_mutualFund_viraFundo() {
        assertThat(typeOf("MUTUAL_FUND", "INVESTMENT_FUND")).isEqualTo(AssetType.FUNDO);
    }

    @Test
    void map_fixedIncome_viraRendaFixa() {
        assertThat(typeOf("FIXED_INCOME", "CDB")).isEqualTo(AssetType.RENDA_FIXA);
    }

    @Test
    void map_securityCoeOther_viramOutro() {
        assertThat(typeOf("SECURITY", null)).isEqualTo(AssetType.OUTRO);
        assertThat(typeOf("COE", null)).isEqualTo(AssetType.OUTRO);
        assertThat(typeOf("OTHER", null)).isEqualTo(AssetType.OUTRO);
    }

    @Test
    void map_tipoDesconhecidoOuNulo_viraOutro() {
        assertThat(typeOf("TIPO_NOVO", null)).isEqualTo(AssetType.OUTRO);
        assertThat(typeOf(null, null)).isEqualTo(AssetType.OUTRO);
    }

    @Test
    void map_investimentoValido_preencheCamposDaConexaoEDaPluggy() {
        PluggyInvestment investment = new PluggyInvestment("inv-1", "CDB FICTICIO", null, "FIXED_INCOME", "CDB",
                new BigDecimal("1234.567"), new BigDecimal("2.5"), "ACTIVE",
                "2026-03-30T00:00:00.000Z", "2025-01-15T00:00:00.000Z", new BigDecimal("1000.005"));

        Asset asset = mapInvestments(investment).assets().getFirst();

        assertThat(asset.getName()).isEqualTo("CDB FICTICIO");
        assertThat(asset.getCurrentValue()).isEqualByComparingTo("1234.57");
        assertThat(asset.getCurrentValue().scale()).isEqualTo(2);
        assertThat(asset.getSubtype()).isEqualTo("CDB");
        assertThat(asset.getQuantity()).isEqualByComparingTo("2.5");
        assertThat(asset.getValueDate()).isEqualTo(LocalDate.of(2026, 3, 30));
        assertThat(asset.getPurchaseDate()).isEqualTo(LocalDate.of(2025, 1, 15));
        assertThat(asset.getInstitution()).isEqualTo("Banco Ficticio");
        assertThat(asset.getPluggyItemId()).isEqualTo(ITEM_ID);
        assertThat(asset.getExternalId()).isEqualTo("inv-1");
        assertThat(asset.getOriginalValue()).isEqualTo(new BigDecimal("1000.01"));
        assertThat(asset.getPerson()).isSameAs(person);
        assertThat(asset.getSource()).isEqualTo(AssetSource.PLUGGY);
    }

    @Test
    void map_investimentoSemAmountOriginal_deixaValorOriginalNulo() {
        Asset asset = mapInvestments(investment("ACTIVE", "10.00", SYNC_DATE)).assets().getFirst();

        assertThat(asset.getOriginalValue()).isNull();
    }

    @Test
    void map_amountDiferenteDoBalance_usaBalance() {
        PluggyInvestment investment = JsonMapper.builder().build().readValue("""
                {"id":"inv-1","name":"CDB FICTICIO","type":"FIXED_INCOME","subtype":"CDB",
                 "amount":1500.00,"balance":1400.00,"status":"ACTIVE","date":"2026-03-30T00:00:00.000Z",
                 "campoQueAAppNaoUsa":"x"}
                """, PluggyInvestment.class);

        Asset asset = mapInvestments(investment).assets().getFirst();

        assertThat(asset.getCurrentValue()).isEqualByComparingTo("1400.00");
    }

    @Test
    void map_dataMalformada_importaSemDataDeValor() {
        PluggyInvestment investment = new PluggyInvestment("inv-1", "CDB FICTICIO", null, "FIXED_INCOME", "CDB",
                BigDecimal.TEN, null, "ACTIVE", "01/12/2026", "15/01/2025", null);

        PluggyMappingResult result = mapInvestments(investment);

        assertThat(result.assets()).hasSize(1);
        assertThat(result.assets().getFirst().getValueDate()).isNull();
        assertThat(result.assets().getFirst().getPurchaseDate()).isNull();
    }

    @Test
    void map_statusTotalWithdrawal_ignoraComoWithdrawn() {
        assertThat(reasonOf(investment("TOTAL_WITHDRAWAL", "10.00", SYNC_DATE)))
                .isEqualTo(IgnoredPosition.Reason.WITHDRAWN);
    }

    @Test
    void map_saldoZero_ignoraComoZeroBalance() {
        assertThat(reasonOf(investment("ACTIVE", "0", SYNC_DATE))).isEqualTo(IgnoredPosition.Reason.ZERO_BALANCE);
    }

    @Test
    void map_saldoNulo_ignoraComoZeroBalance() {
        assertThat(reasonOf(investment("ACTIVE", null, SYNC_DATE))).isEqualTo(IgnoredPosition.Reason.ZERO_BALANCE);
    }

    @Test
    void map_dataDeValor31DiasAntes_ignoraComoStale() {
        assertThat(reasonOf(investment("ACTIVE", "10.00", SYNC_DATE.minusDays(31))))
                .isEqualTo(IgnoredPosition.Reason.STALE);
    }

    @Test
    void map_dataDeValorExatamente30DiasAntes_importa() {
        PluggyMappingResult result = mapInvestments(investment("ACTIVE", "10.00", SYNC_DATE.minusDays(30)));

        assertThat(result.assets()).hasSize(1);
        assertThat(result.ignored()).isEmpty();
    }

    @Test
    void map_withdrawnZeradoEStale_prevaleceWithdrawn() {
        assertThat(reasonOf(investment("TOTAL_WITHDRAWAL", "0", SYNC_DATE.minusDays(90))))
                .isEqualTo(IgnoredPosition.Reason.WITHDRAWN);
    }

    @Test
    void map_zeradoEStale_prevaleceZeroBalance() {
        assertThat(reasonOf(investment("ACTIVE", "0", SYNC_DATE.minusDays(90))))
                .isEqualTo(IgnoredPosition.Reason.ZERO_BALANCE);
    }

    @Test
    void map_ignorado_trazONomeDaPosicao() {
        IgnoredPosition ignored = mapInvestments(investment("TOTAL_WITHDRAWAL", "10.00", SYNC_DATE))
                .ignored().getFirst();

        assertThat(ignored.name()).isEqualTo("CDB FICTICIO");
    }

    @Test
    void map_doisLotesDoMesmoCode_viramDoisAtivosComIdsProprios() {
        PluggyInvestment lote1 = new PluggyInvestment("inv-1", "FII FICTICIO", "FICT11", "EQUITY", "REAL_ESTATE_FUND",
                new BigDecimal("100.00"), BigDecimal.ONE, "ACTIVE", "2026-03-30T00:00:00.000Z", null, null);
        PluggyInvestment lote2 = new PluggyInvestment("inv-2", "FII FICTICIO", "FICT11", "EQUITY", "REAL_ESTATE_FUND",
                new BigDecimal("200.00"), BigDecimal.TWO, "ACTIVE", "2026-03-30T00:00:00.000Z", null, null);

        assertThat(mapInvestments(lote1, lote2).assets()).extracting(Asset::getExternalId)
                .containsExactly("inv-1", "inv-2");
    }

    @Test
    void map_contaCredit_ignoraComoCreditAccount() {
        PluggyMappingResult result = mapAccounts(new PluggyAccount("acc-2", "CREDIT", "CREDIT_CARD", "Cartao ficticio", new BigDecimal("-50.00")));

        assertThat(result.assets()).isEmpty();
        assertThat(result.ignored()).containsExactly(
                new IgnoredPosition("Cartao ficticio", IgnoredPosition.Reason.CREDIT_ACCOUNT));
    }

    @Test
    void map_contaCorrenteComSaldo_viraContaComNomeDaInstituicao() {
        Asset asset = mapAccounts(new PluggyAccount("acc-1", "BANK", "CHECKING_ACCOUNT", "Conta ficticia", new BigDecimal("80.919")))
                .assets().getFirst();

        assertThat(asset.getType()).isEqualTo(AssetType.CONTA);
        assertThat(asset.getName()).isEqualTo("Conta corrente Banco Ficticio");
        assertThat(asset.getCurrentValue()).isEqualByComparingTo("80.92");
        assertThat(asset.getValueDate()).isEqualTo(SYNC_DATE);
        assertThat(asset.getSubtype()).isEqualTo("CHECKING_ACCOUNT");
        assertThat(asset.getExternalId()).isEqualTo("acc-1");
        assertThat(asset.getOriginalValue()).isNull();
        assertThat(asset.getQuantity()).isNull();
        assertThat(asset.getPurchaseDate()).isNull();
        assertThat(asset.getSource()).isEqualTo(AssetSource.PLUGGY);
        assertThat(asset.getPluggyItemId()).isEqualTo(ITEM_ID);
        assertThat(asset.getPerson()).isSameAs(person);
    }

    @Test
    void map_poupancaComSaldo_viraContaComNomePoupanca() {
        Asset asset = mapAccounts(new PluggyAccount("acc-1", "BANK", "SAVINGS_ACCOUNT", "Poupanca ficticia", BigDecimal.TEN))
                .assets().getFirst();

        assertThat(asset.getName()).isEqualTo("Poupança Banco Ficticio");
    }

    @Test
    void map_poupancaZerada_ignoraComoZeroBalance() {
        PluggyMappingResult result = mapAccounts(new PluggyAccount("acc-1", "BANK", "SAVINGS_ACCOUNT", "Poupanca ficticia", BigDecimal.ZERO));

        assertThat(result.assets()).isEmpty();
        assertThat(result.ignored()).containsExactly(
                new IgnoredPosition("Poupança Banco Ficticio", IgnoredPosition.Reason.ZERO_BALANCE));
    }

    private AssetType typeOf(String type, String subtype) {
        PluggyInvestment investment = new PluggyInvestment("inv-1", "ATIVO FICTICIO", null, type, subtype,
                BigDecimal.TEN, null, "ACTIVE", SYNC_DATE + "T00:00:00.000Z", null, null);
        return mapInvestments(investment).assets().getFirst().getType();
    }

    private IgnoredPosition.Reason reasonOf(PluggyInvestment investment) {
        PluggyMappingResult result = mapInvestments(investment);
        assertThat(result.assets()).isEmpty();
        return result.ignored().getFirst().reason();
    }

    private PluggyInvestment investment(String status, String balance, LocalDate date) {
        return new PluggyInvestment("inv-1", "CDB FICTICIO", null, "FIXED_INCOME", "CDB",
                balance == null ? null : new BigDecimal(balance), null, status, date + "T00:00:00.000Z", null, null);
    }

    private PluggyMappingResult mapInvestments(PluggyInvestment... investments) {
        return PluggyAssetMapper.map(List.of(investments), List.of(), CONNECTION, person, SYNC_DATE);
    }

    private PluggyMappingResult mapAccounts(PluggyAccount... accounts) {
        return PluggyAssetMapper.map(List.of(), List.of(accounts), CONNECTION, person, SYNC_DATE);
    }

    private static Person person() {
        Person person = new Person();
        person.setName("Ana");
        return person;
    }
}
