package com.aque.pluggy;

import com.aque.asset.AssetRepository;
import com.aque.asset.dto.response.AssetSyncResponse;
import com.aque.asset.dto.response.ConnectionSyncResult;
import com.aque.person.PersonRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

// Unidade, não integração: o caminho testado é o banco recusando a gravação do estado da
// conexão, o que não dá pra provocar de forma confiável num Postgres de verdade
@ExtendWith(MockitoExtension.class)
class PluggySyncServiceUnitTest {

    private static final String ITEM_ALFA = "item-alfa";
    private static final String ITEM_BETA = "item-beta";

    @Mock
    private PluggyClient pluggyClient;
    @Mock
    private AssetRepository assetRepository;
    @Mock
    private PersonRepository personRepository;
    @Mock
    private PluggyConnectionRepository connectionRepository;
    @Mock
    private TransactionTemplate transactionTemplate;

    private PluggySyncService service;

    @BeforeEach
    void setup() {
        doAnswer(inv -> {
            inv.<Consumer<TransactionStatus>>getArgument(0).accept(null);
            return null;
        }).when(transactionTemplate).executeWithoutResult(any());
        Clock clock = Clock.fixed(Instant.parse("2026-03-31T10:00:00Z"), ZoneId.of("America/Sao_Paulo"));
        service = new PluggySyncService(pluggyClient, assetRepository, personRepository, connectionRepository,
                transactionTemplate, clock, "client-id-ficticio", "segredo-ficticio",
                "Banco Alfa=" + ITEM_ALFA + ",Banco Beta=" + ITEM_BETA);
    }

    @Test
    void sync_gravacaoDaFalhaLancando_devolveFailedESegueParaAProximaConexao() {
        when(pluggyClient.fetchInvestments(ITEM_ALFA)).thenThrow(new PluggyException("PLUGGY_UNAVAILABLE"));
        when(connectionRepository.save(argThat(state -> state != null && ITEM_ALFA.equals(state.getItemId()))))
                .thenThrow(new DataAccessResourceFailureException("banco fora do ar"));
        when(pluggyClient.fetchInvestments(ITEM_BETA)).thenReturn(List.of(new PluggyInvestment(
                "inv-1", "CDB FICTICIO", null, "FIXED_INCOME", "CDB", new BigDecimal("50.00"), null,
                "ACTIVE", "2026-03-30T00:00:00.000Z", null, null)));
        when(pluggyClient.fetchAccounts(ITEM_BETA)).thenReturn(List.of());

        AssetSyncResponse response = service.sync();

        assertThat(response.connections()).extracting(ConnectionSyncResult::status)
                .containsExactly(ConnectionSyncResult.Status.FAILED, ConnectionSyncResult.Status.SUCCESS);
        assertThat(response.connections().getFirst().error()).isEqualTo("PLUGGY_UNAVAILABLE");
        verify(assetRepository).saveAll(anyList());
    }
}
