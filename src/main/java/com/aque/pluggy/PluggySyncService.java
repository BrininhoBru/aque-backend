package com.aque.pluggy;

import com.aque.asset.Asset;
import com.aque.asset.AssetRepository;
import com.aque.asset.AssetSource;
import com.aque.asset.dto.response.AssetSyncResponse;
import com.aque.asset.dto.response.ConnectionSyncResult;
import com.aque.asset.dto.response.PluggyConnectionResponse;
import com.aque.exception.BusinessException;
import com.aque.person.Person;
import com.aque.person.PersonRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Sincroniza os ativos de banco com a Pluggy. Por conexão, numa transação própria, apaga as
 * linhas PLUGGY daquele item e grava as novas — idempotente sem depender do id da Pluggy.
 * Falha numa conexão mantém os ativos anteriores dela e não impede as outras.
 */
@Slf4j
@Service
public class PluggySyncService {

    static final String PERSON_NOT_FOUND = "PERSON_NOT_FOUND";
    static final String UNEXPECTED_ERROR = "UNEXPECTED_ERROR";
    private static final int LAST_ERROR_MAX_LENGTH = 100;

    private final PluggyClient pluggyClient;
    private final AssetRepository assetRepository;
    private final PersonRepository personRepository;
    private final PluggyConnectionRepository connectionRepository;
    private final TransactionTemplate transactionTemplate;
    private final Clock clock;
    private final boolean hasCredentials;
    private final List<PluggyConnectionConfig> connections;

    // ponytail: lock em memória — basta com uma instância só (o Pi); ShedLock se escalar
    private final ReentrantLock lock = new ReentrantLock();

    public PluggySyncService(PluggyClient pluggyClient,
                             AssetRepository assetRepository,
                             PersonRepository personRepository,
                             PluggyConnectionRepository connectionRepository,
                             TransactionTemplate transactionTemplate,
                             Clock clock,
                             @Value("${app.pluggy.client-id}") String clientId,
                             @Value("${app.pluggy.client-secret}") String clientSecret,
                             @Value("${app.pluggy.item-ids}") String itemIds) {
        this.pluggyClient = pluggyClient;
        this.assetRepository = assetRepository;
        this.personRepository = personRepository;
        this.connectionRepository = connectionRepository;
        this.transactionTemplate = transactionTemplate;
        this.clock = clock;
        this.hasCredentials = !clientId.isBlank() && !clientSecret.isBlank();
        this.connections = PluggyConnectionConfig.parse(itemIds);
    }

    public boolean isConfigured() {
        return hasCredentials && !connections.isEmpty();
    }

    public AssetSyncResponse sync() {
        if (!isConfigured()) {
            throw new BusinessException("Integração com a Pluggy não configurada", HttpStatus.CONFLICT);
        }
        if (!lock.tryLock()) {
            throw new BusinessException("Sincronização já em andamento", HttpStatus.CONFLICT);
        }

        try {
            LocalDateTime syncedAt = now();
            List<ConnectionSyncResult> results = new ArrayList<>();
            for (PluggyConnectionConfig connection : connections) {
                results.add(syncConnection(connection));
            }
            return new AssetSyncResponse(syncedAt, results);
        } finally {
            lock.unlock();
        }
    }

    public List<PluggyConnectionResponse> getConnections() {
        if (!isConfigured()) {
            return List.of();
        }
        return connections.stream()
                .map(connection -> PluggyConnectionResponse.from(
                        connection.institution(),
                        connectionRepository.findById(connection.itemId()).orElse(null)))
                .toList();
    }

    private ConnectionSyncResult syncConnection(PluggyConnectionConfig connection) {
        LocalDateTime attemptAt = now();
        try {
            Person person = resolvePerson(connection);
            // chamadas de rede fora da transação: não seguram conexão do banco por até 30s
            List<PluggyInvestment> investments = pluggyClient.fetchInvestments(connection.itemId());
            List<PluggyAccount> accounts = pluggyClient.fetchAccounts(connection.itemId());
            PluggyMappingResult mapped = PluggyAssetMapper.map(
                    investments, accounts, connection, person, attemptAt.toLocalDate());

            transactionTemplate.executeWithoutResult(status -> {
                assetRepository.deleteBySourceAndPluggyItemId(AssetSource.PLUGGY, connection.itemId());
                assetRepository.saveAll(mapped.assets());
                PluggyConnection state = connectionState(connection);
                state.setLastAttemptAt(attemptAt);
                state.setLastSuccessAt(attemptAt);
                state.setLastError(null);
                connectionRepository.save(state);
            });

            BigDecimal totalValue = mapped.assets().stream()
                    .map(Asset::getCurrentValue)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            return ConnectionSyncResult.success(
                    connection.institution(), mapped.assets().size(), totalValue, mapped.ignored());
        } catch (PluggyException e) {
            return fail(connection, attemptAt, e.getCode());
        } catch (RuntimeException e) {
            // só o tipo: a mensagem de um erro de banco pode carregar nome ou valor de ativo
            log.error("Erro inesperado sincronizando a conexão {}: {}",
                    connection.institution(), e.getClass().getSimpleName());
            return fail(connection, attemptAt, UNEXPECTED_ERROR);
        }
    }

    private ConnectionSyncResult fail(PluggyConnectionConfig connection, LocalDateTime attemptAt, String code) {
        String error = code.length() > LAST_ERROR_MAX_LENGTH ? code.substring(0, LAST_ERROR_MAX_LENGTH) : code;
        log.error("Falha ao sincronizar a conexão {} com a Pluggy: {}", connection.institution(), error);
        try {
            transactionTemplate.executeWithoutResult(status -> {
                PluggyConnection state = connectionState(connection);
                state.setLastAttemptAt(attemptAt);
                state.setLastError(error);
                connectionRepository.save(state);
            });
        } catch (RuntimeException e) {
            // não registrar o erro não pode impedir as próximas conexões nem virar 500
            log.error("Falha ao registrar o erro da conexão {}: {}",
                    connection.institution(), e.getClass().getSimpleName());
        }
        return ConnectionSyncResult.failed(connection.institution(), error);
    }

    private Person resolvePerson(PluggyConnectionConfig connection) {
        if (connection.personName() == null) {
            return null;
        }
        return personRepository.findByNameIgnoreCase(connection.personName())
                .orElseThrow(() -> new PluggyException(PERSON_NOT_FOUND));
    }

    private PluggyConnection connectionState(PluggyConnectionConfig connection) {
        PluggyConnection state = connectionRepository.findById(connection.itemId()).orElseGet(PluggyConnection::new);
        state.setItemId(connection.itemId());
        state.setInstitution(connection.institution());
        return state;
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS);
    }
}
