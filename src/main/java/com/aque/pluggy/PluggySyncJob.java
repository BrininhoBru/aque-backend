package com.aque.pluggy;

import com.aque.asset.dto.response.AssetSyncResponse;
import com.aque.asset.dto.response.ConnectionSyncResult;
import com.aque.exception.BusinessException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Lazy;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Sincronização diária com a Pluggy. O endpoint POST /assets/sync faz o mesmo sob demanda. */
@Slf4j
@Component
@Lazy(false) // prod usa spring.main.lazy-initialization=true: sem isso o job nunca seria agendado
@RequiredArgsConstructor
public class PluggySyncJob {

    private final PluggySyncService syncService;

    @Scheduled(cron = "0 0 7 * * *", zone = "America/Sao_Paulo")
    public void syncDaily() {
        if (!syncService.isConfigured()) {
            log.info("Integração com a Pluggy não configurada — sincronização diária ignorada");
            return;
        }

        try {
            AssetSyncResponse response = syncService.sync();
            long failed = response.connections().stream()
                    .filter(result -> result.status() == ConnectionSyncResult.Status.FAILED)
                    .count();
            log.info("Sincronização diária com a Pluggy concluída: {} conexões, {} com falha",
                    response.connections().size(), failed);
        } catch (BusinessException e) {
            // só "já em andamento" chega aqui (configuração já foi checada): não é erro
            log.info("Sincronização diária com a Pluggy não executada: {}", e.getMessage());
        }
    }
}
