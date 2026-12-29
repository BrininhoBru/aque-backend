package com.aque.asset;

import com.aque.asset.dto.request.AssetGoalRequest;
import com.aque.asset.dto.request.AssetRequest;
import com.aque.asset.dto.response.AssetResponse;
import com.aque.asset.dto.response.NetWorthResponse;
import com.aque.exception.BusinessException;
import com.aque.goal.GoalLink;
import com.aque.goal.GoalLinkRepository;
import com.aque.goal.GoalRepository;
import com.aque.person.Person;
import com.aque.person.PersonRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class AssetService {

    private final AssetRepository assetRepository;
    private final PersonRepository personRepository;
    private final GoalLinkRepository goalLinkRepository;
    private final GoalRepository goalRepository;

    public List<AssetResponse> findAll(UUID personId) {
        List<Asset> assets = personId != null
                ? assetRepository.findByPersonId(personId)
                : assetRepository.findAll();

        // one query for all the links, not one per asset
        Map<String, GoalLink> links = goalLinkRepository
                .findAllById(assets.stream().map(Asset::linkKey).toList()).stream()
                .collect(Collectors.toMap(GoalLink::getAssetKey, Function.identity()));

        return assets.stream()
                .map(asset -> AssetResponse.from(asset, links.get(asset.linkKey())))
                .toList();
    }

    public AssetResponse create(AssetRequest request) {
        Asset asset = new Asset();
        asset.setName(request.name());
        asset.setType(request.type());
        asset.setCurrentValue(request.currentValue());
        asset.setPerson(resolvePerson(request.personId()));
        asset.setSource(AssetSource.MANUAL);
        // a brand new asset has no link yet
        return AssetResponse.from(assetRepository.save(asset), null);
    }

    public AssetResponse update(UUID id, AssetRequest request) {
        Asset asset = findById(id);
        rejectIfPluggy(asset, "Ativo sincronizado pela Pluggy não pode ser editado");

        asset.setName(request.name());
        asset.setType(request.type());
        asset.setCurrentValue(request.currentValue());
        asset.setPerson(resolvePerson(request.personId()));

        return toResponse(assetRepository.save(asset));
    }

    @Transactional
    public void delete(UUID id) {
        Asset asset = findById(id);
        rejectIfPluggy(asset, "Ativo sincronizado pela Pluggy não pode ser excluído");
        assetRepository.delete(asset);
        goalLinkRepository.deleteById(asset.linkKey());
    }

    // all or nothing: everything is checked before the first write
    @Transactional
    public void assignGoal(AssetGoalRequest request) {
        HashSet<UUID> ids = new HashSet<>(request.assetIds());
        List<Asset> assets = assetRepository.findAllById(ids);
        if (assets.size() != ids.size()) {
            // a Pluggy asset gets a new id on every sync, so the page may be stale
            throw new BusinessException(
                    "Ativo não encontrado. Atualize a página e tente novamente",
                    HttpStatus.NOT_FOUND
            );
        }
        if (request.goalId() != null) {
            goalRepository.findById(request.goalId())
                    .orElseThrow(() -> new BusinessException("Caixinha não encontrada", HttpStatus.NOT_FOUND))
                    .requireActive();
        }

        goalLinkRepository.saveAll(assets.stream()
                .map(Asset::linkKey)
                .distinct()
                .map(key -> new GoalLink(key, request.goalId()))
                .toList());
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

    private AssetResponse toResponse(Asset asset) {
        return AssetResponse.from(asset, goalLinkRepository.findById(asset.linkKey()).orElse(null));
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
