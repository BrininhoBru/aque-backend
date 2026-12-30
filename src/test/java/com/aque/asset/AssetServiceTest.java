package com.aque.asset;

import com.aque.asset.dto.request.AssetRequest;
import com.aque.asset.dto.response.AssetResponse;
import com.aque.asset.dto.response.NetWorthResponse;
import com.aque.exception.BusinessException;
import com.aque.goal.GoalLinkRepository;
import com.aque.goal.GoalRepository;
import com.aque.person.Person;
import com.aque.person.PersonRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AssetServiceTest {

    @Mock
    private AssetRepository assetRepository;

    @Mock
    private PersonRepository personRepository;

    @Mock
    private GoalLinkRepository goalLinkRepository;

    @Mock
    private GoalRepository goalRepository;

    @InjectMocks
    private AssetService service;

    private Asset vale3;
    private Person bruno;

    @BeforeEach
    void setup() {
        bruno = new Person();
        bruno.setId(UUID.randomUUID());
        bruno.setName("Bruno");

        vale3 = new Asset();
        vale3.setId(UUID.randomUUID());
        vale3.setName("VALE3");
        vale3.setType(AssetType.ACAO);
        vale3.setCurrentValue(new BigDecimal("314.48"));
        vale3.setSource(AssetSource.MANUAL);
    }

    @Test
    void findAll_semFiltro_retornaTodos() {
        when(assetRepository.findAll()).thenReturn(List.of(vale3));

        List<AssetResponse> result = service.findAll(null);

        assertThat(result).hasSize(1);
        verify(assetRepository).findAll();
    }

    @Test
    void findAll_comPersonId_usaFindByPersonId() {
        when(assetRepository.findByPersonId(bruno.getId())).thenReturn(List.of(vale3));

        List<AssetResponse> result = service.findAll(bruno.getId());

        assertThat(result).hasSize(1);
        verify(assetRepository).findByPersonId(bruno.getId());
    }

    @Test
    void create_semPersonId_criaComSucesso() {
        var request = new AssetRequest("VALE3", AssetType.ACAO, new BigDecimal("314.48"), null);
        when(assetRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        AssetResponse response = service.create(request);

        assertThat(response.name()).isEqualTo("VALE3");
        assertThat(response.currentValue()).isEqualByComparingTo("314.48");
        assertThat(response.person()).isNull();
        verifyNoMoreInteractions(personRepository);
    }

    @Test
    void create_comPersonIdValido_associaPessoa() {
        var request = new AssetRequest("VALE3", AssetType.ACAO, new BigDecimal("314.48"), bruno.getId());
        when(personRepository.findById(bruno.getId())).thenReturn(Optional.of(bruno));
        when(assetRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        AssetResponse response = service.create(request);

        assertThat(response.person()).isNotNull();
        assertThat(response.person().id()).isEqualTo(bruno.getId());
    }

    @Test
    void create_comPersonIdInexistente_lancaBusinessException404() {
        UUID unknownPersonId = UUID.randomUUID();
        var request = new AssetRequest("VALE3", AssetType.ACAO, new BigDecimal("314.48"), unknownPersonId);
        when(personRepository.findById(unknownPersonId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.create(request))
                .isInstanceOf(BusinessException.class)
                .extracting("status").isEqualTo(HttpStatus.NOT_FOUND);

        verifyNoMoreInteractions(assetRepository);
    }

    @Test
    void update_ativoExistente_atualizaComSucesso() {
        var request = new AssetRequest("VALE3 Atualizado", AssetType.ACAO, new BigDecimal("400.00"), null);
        when(assetRepository.findById(vale3.getId())).thenReturn(Optional.of(vale3));
        when(assetRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        AssetResponse response = service.update(vale3.getId(), request);

        assertThat(response.name()).isEqualTo("VALE3 Atualizado");
        assertThat(response.currentValue()).isEqualByComparingTo("400.00");
    }

    @Test
    void update_ativoNaoEncontrado_lancaBusinessException404() {
        UUID id = UUID.randomUUID();
        when(assetRepository.findById(id)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.update(id, new AssetRequest("X", AssetType.OUTRO, BigDecimal.ZERO, null)))
                .isInstanceOf(BusinessException.class)
                .extracting("status").isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    void delete_ativoExistente_removeComSucesso() {
        when(assetRepository.findById(vale3.getId())).thenReturn(Optional.of(vale3));

        service.delete(vale3.getId());

        verify(assetRepository).delete(vale3);
    }

    @Test
    void delete_ativoNaoEncontrado_lancaBusinessException404() {
        UUID id = UUID.randomUUID();
        when(assetRepository.findById(id)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.delete(id))
                .isInstanceOf(BusinessException.class)
                .extracting("status").isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    void getNetWorth_comAtivos_retornaSoma() {
        when(assetRepository.sumCurrentValue()).thenReturn(new BigDecimal("314.48"));

        NetWorthResponse response = service.getNetWorth();

        assertThat(response.totalValue()).isEqualByComparingTo("314.48");
    }

    @Test
    void getNetWorth_semAtivos_retornaZero() {
        when(assetRepository.sumCurrentValue()).thenReturn(BigDecimal.ZERO);

        NetWorthResponse response = service.getNetWorth();

        assertThat(response.totalValue()).isEqualByComparingTo("0");
    }

    @Test
    void create_qualquerRequest_gravaSourceManual() {
        var request = new AssetRequest("Conta ficticia", AssetType.CONTA, new BigDecimal("10.00"), null);
        when(assetRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        AssetResponse response = service.create(request);

        assertThat(response.source()).isEqualTo(AssetSource.MANUAL);
        assertThat(response.type()).isEqualTo(AssetType.CONTA);
    }

    @Test
    void update_ativoPluggy_lancaBusinessException409() {
        vale3.setSource(AssetSource.PLUGGY);
        when(assetRepository.findById(vale3.getId())).thenReturn(Optional.of(vale3));

        assertThatThrownBy(() -> service.update(vale3.getId(), new AssetRequest("X", AssetType.OUTRO, BigDecimal.ONE, null)))
                .isInstanceOf(BusinessException.class)
                .hasMessage("Ativo sincronizado pela Pluggy não pode ser editado")
                .extracting("status").isEqualTo(HttpStatus.CONFLICT);
    }

    @Test
    void delete_ativoPluggy_lancaBusinessException409() {
        vale3.setSource(AssetSource.PLUGGY);
        when(assetRepository.findById(vale3.getId())).thenReturn(Optional.of(vale3));

        assertThatThrownBy(() -> service.delete(vale3.getId()))
                .isInstanceOf(BusinessException.class)
                .hasMessage("Ativo sincronizado pela Pluggy não pode ser excluído")
                .extracting("status").isEqualTo(HttpStatus.CONFLICT);
    }
}
