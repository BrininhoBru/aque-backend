package com.aque.goal;

import com.aque.asset.Asset;
import com.aque.asset.AssetRepository;
import com.aque.exception.BusinessException;
import com.aque.goal.dto.request.GoalOrderRequest;
import com.aque.goal.dto.request.GoalRequest;
import com.aque.goal.dto.response.GoalResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class GoalService {

    private final GoalRepository goalRepository;
    private final Clock clock;
    private final GoalLinkRepository goalLinkRepository;
    private final AssetRepository assetRepository;

    public List<GoalResponse> findAll() {
        Map<UUID, BigDecimal> saved = savedByGoal();
        return goalRepository.findAllByOrderByPosition().stream()
                .map(goal -> toResponse(goal, saved))
                .toList();
    }

    public GoalResponse create(GoalRequest request) {
        Goal goal = new Goal();
        goal.setPosition(goalRepository.nextPosition());
        return save(goal, request);
    }

    public GoalResponse update(UUID id, GoalRequest request) {
        return save(findById(id), request);
    }

    public void delete(UUID id) {
        goalRepository.delete(findById(id));
    }

    @Transactional
    public void reorder(GoalOrderRequest request) {
        List<UUID> ids = request.goalIds();
        Map<UUID, Goal> active = goalRepository.findByCompletedAtIsNull().stream()
                .collect(Collectors.toMap(Goal::getId, Function.identity()));

        // same size and same set: nothing missing, extra or repeated
        if (ids.size() != active.size() || !active.keySet().equals(new HashSet<>(ids))) {
            throw new BusinessException(
                    "A ordem deve trazer exatamente as caixinhas ativas",
                    HttpStatus.BAD_REQUEST
            );
        }

        for (int i = 0; i < ids.size(); i++) {
            active.get(ids.get(i)).setPosition(i + 1);
        }
    }

    private GoalResponse save(Goal goal, GoalRequest request) {
        goal.setName(request.name());
        goal.setTargetAmount(request.targetAmount());
        goal.setTargetDate(request.targetDate());
        return toResponse(goalRepository.save(goal), savedByGoal());
    }

    private GoalResponse toResponse(Goal goal, Map<UUID, BigDecimal> saved) {
        return GoalResponse.from(goal, saved.getOrDefault(goal.getId(), BigDecimal.ZERO), LocalDate.now(clock));
    }

    // current value of the linked assets; a link whose asset is gone adds nothing
    private Map<UUID, BigDecimal> savedByGoal() {
        Map<String, UUID> goalByAssetKey = goalLinkRepository.findByGoalIdIsNotNull().stream()
                .collect(Collectors.toMap(GoalLink::getAssetKey, GoalLink::getGoalId));
        return assetRepository.findAll().stream()
                .filter(asset -> goalByAssetKey.containsKey(asset.linkKey()))
                .collect(Collectors.toMap(
                        asset -> goalByAssetKey.get(asset.linkKey()),
                        Asset::getCurrentValue,
                        BigDecimal::add));
    }

    private Goal findById(UUID id) {
        return goalRepository.findById(id)
                .orElseThrow(() -> new BusinessException(
                        "Caixinha não encontrada",
                        HttpStatus.NOT_FOUND
                ));
    }
}
