package com.aque.goal;

import com.aque.asset.Asset;
import com.aque.asset.AssetRepository;
import com.aque.category.CategoryType;
import com.aque.exception.BusinessException;
import com.aque.goal.dto.request.GoalOrderRequest;
import com.aque.goal.dto.request.GoalRequest;
import com.aque.goal.dto.response.AvailabilityResponse;
import com.aque.goal.dto.response.GoalResponse;
import com.aque.transaction.TransactionRepository;
import com.aque.transaction.TransactionStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Service
@RequiredArgsConstructor
public class GoalService {

    private final GoalRepository goalRepository;
    private final Clock clock;
    private final GoalLinkRepository goalLinkRepository;
    private final AssetRepository assetRepository;
    private final TransactionRepository transactionRepository;

    public List<GoalResponse> findAll() {
        Map<UUID, BigDecimal> saved = savedByGoal();
        return goalRepository.findAllForListing().stream()
                .map(goal -> toResponse(goal, saved))
                .toList();
    }

    // what is still free to set aside in the current month; can be negative
    public AvailabilityResponse availability() {
        YearMonth current = YearMonth.now(clock);
        int month = current.getMonthValue();
        int year = current.getYear();

        BigDecimal leftover = transactionRepository
                .sumPaid(month, year, CategoryType.RECEITA, TransactionStatus.PAGO)
                .subtract(transactionRepository
                        .sumPaid(month, year, CategoryType.DESPESA, TransactionStatus.PAGO));
        BigDecimal pending = transactionRepository.sumPending(month, year, CategoryType.DESPESA);

        Map<String, UUID> goalByAssetKey = goalByAssetKey();
        BigDecimal saved = linkedAssets(goalByAssetKey)
                .filter(asset -> asset.getPurchaseDate() != null
                        && YearMonth.from(asset.getPurchaseDate()).equals(current))
                .map(asset -> asset.getOriginalValue() != null ? asset.getOriginalValue() : asset.getCurrentValue())
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        return new AvailabilityResponse(year, month, leftover, saved, pending,
                leftover.subtract(saved).subtract(pending));
    }

    public GoalResponse create(GoalRequest request) {
        Goal goal = new Goal();
        goal.setPosition(goalRepository.nextPosition());
        return save(goal, request);
    }

    public GoalResponse update(UUID id, GoalRequest request) {
        Goal goal = findById(id);
        goal.requireActive();
        return save(goal, request);
    }

    // releases the linked assets: without a link they are pending again
    @Transactional
    public GoalResponse complete(UUID id) {
        Goal goal = findById(id);
        goal.requireActive();
        goal.setCompletedAt(LocalDateTime.now(clock));
        goalLinkRepository.deleteByGoalId(id);
        // its links are gone, so nothing is saved in it anymore
        return toResponse(goal, Map.of());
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
        Map<String, UUID> goalByAssetKey = goalByAssetKey();
        return linkedAssets(goalByAssetKey)
                .collect(Collectors.toMap(
                        asset -> goalByAssetKey.get(asset.linkKey()),
                        Asset::getCurrentValue,
                        BigDecimal::add));
    }

    private Stream<Asset> linkedAssets(Map<String, UUID> goalByAssetKey) {
        return assetRepository.findAll().stream()
                .filter(asset -> goalByAssetKey.containsKey(asset.linkKey()));
    }

    private Map<String, UUID> goalByAssetKey() {
        return goalLinkRepository.findByGoalIdIsNotNull().stream()
                .collect(Collectors.toMap(GoalLink::getAssetKey, GoalLink::getGoalId));
    }

    private Goal findById(UUID id) {
        return goalRepository.findById(id)
                .orElseThrow(() -> new BusinessException(
                        "Caixinha não encontrada",
                        HttpStatus.NOT_FOUND
                ));
    }
}
