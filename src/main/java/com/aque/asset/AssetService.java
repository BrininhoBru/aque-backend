package com.aque.asset;

import com.aque.asset.dto.request.AssetRequest;
import com.aque.asset.dto.response.AssetResponse;
import com.aque.asset.dto.response.NetWorthResponse;
import com.aque.exception.BusinessException;
import com.aque.person.Person;
import com.aque.person.PersonRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class AssetService {

    private final AssetRepository assetRepository;
    private final PersonRepository personRepository;

    public List<AssetResponse> findAll(UUID personId) {
        List<Asset> assets = personId != null
                ? assetRepository.findByPersonId(personId)
                : assetRepository.findAll();

        return assets.stream()
                .map(AssetResponse::from)
                .toList();
    }

    public AssetResponse create(AssetRequest request) {
        Asset asset = new Asset();
        asset.setName(request.name());
        asset.setType(request.type());
        asset.setCurrentValue(request.currentValue());
        asset.setPerson(resolvePerson(request.personId()));
        asset.setSource(AssetSource.MANUAL);
        return AssetResponse.from(assetRepository.save(asset));
    }

    public AssetResponse update(UUID id, AssetRequest request) {
        Asset asset = findById(id);
        rejectIfPluggy(asset, "Ativo sincronizado pela Pluggy não pode ser editado");

        asset.setName(request.name());
        asset.setType(request.type());
        asset.setCurrentValue(request.currentValue());
        asset.setPerson(resolvePerson(request.personId()));

        return AssetResponse.from(assetRepository.save(asset));
    }

    public void delete(UUID id) {
        Asset asset = findById(id);
        rejectIfPluggy(asset, "Ativo sincronizado pela Pluggy não pode ser excluído");
        assetRepository.delete(asset);
    }

    public NetWorthResponse getNetWorth() {
        return new NetWorthResponse(assetRepository.sumCurrentValue());
    }

    // ativo da Pluggy é reescrito a cada sincronização: uma edição manual sumiria na próxima
    private void rejectIfPluggy(Asset asset, String message) {
        if (asset.getSource() == AssetSource.PLUGGY) {
            throw new BusinessException(message, HttpStatus.CONFLICT);
        }
    }

    private Asset findById(UUID id) {
        return assetRepository.findById(id)
                .orElseThrow(() -> new BusinessException(
                        "Ativo não encontrado",
                        HttpStatus.NOT_FOUND
                ));
    }

    private Person resolvePerson(UUID personId) {
        if (personId == null) {
            return null;
        }

        return personRepository.findById(personId)
                .orElseThrow(() -> new BusinessException(
                        "Pessoa não encontrada",
                        HttpStatus.NOT_FOUND
                ));
    }
}
