package com.aque.pluggy;

import com.aque.asset.dto.response.AssetSyncResponse;
import com.aque.exception.BusinessException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.annotation.Lazy;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PluggySyncJobTest {

    @Mock
    private PluggySyncService syncService;

    @InjectMocks
    private PluggySyncJob job;

    @Test
    void classe_perfilProdComLazyInit_temLazyFalse() {
        Lazy lazy = PluggySyncJob.class.getAnnotation(Lazy.class);

        assertThat(lazy).isNotNull();
        assertThat(lazy.value()).isFalse();
    }

    @Test
    void syncDaily_agendamento_rodaAs7hDeSaoPaulo() throws NoSuchMethodException {
        Scheduled scheduled = PluggySyncJob.class.getMethod("syncDaily").getAnnotation(Scheduled.class);

        assertThat(scheduled.cron()).isEqualTo("0 0 7 * * *");
        assertThat(scheduled.zone()).isEqualTo("America/Sao_Paulo");
    }

    @Test
    void syncDaily_semConfiguracao_naoSincronizaNemLanca() {
        when(syncService.isConfigured()).thenReturn(false);

        assertThatCode(job::syncDaily).doesNotThrowAnyException();

        verify(syncService, never()).sync();
    }

    @Test
    void syncDaily_sincronizacaoJaEmAndamento_naoLanca() {
        when(syncService.isConfigured()).thenReturn(true);
        when(syncService.sync()).thenThrow(new BusinessException("Sincronização já em andamento", HttpStatus.CONFLICT));

        assertThatCode(job::syncDaily).doesNotThrowAnyException();
    }

    @Test
    void syncDaily_configurado_delegaAoService() {
        when(syncService.isConfigured()).thenReturn(true);
        when(syncService.sync()).thenReturn(new AssetSyncResponse(LocalDateTime.now(), List.of()));

        job.syncDaily();

        verify(syncService).sync();
    }
}
