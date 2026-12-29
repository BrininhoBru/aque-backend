package com.aque.goal;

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

    public List<GoalResponse> findAll() {
        return goalRepository.findAllByOrderByPosition().stream()
                .map(this::toResponse)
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

        // mesmo tamanho e mesmo conjunto: sem faltantes, sobras nem repetidos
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
        return toResponse(goalRepository.save(goal));
    }

    // guardado fica em zero até existir a ligação com investimentos
    private GoalResponse toResponse(Goal goal) {
        return GoalResponse.from(goal, BigDecimal.ZERO, LocalDate.now(clock));
    }

    private Goal findById(UUID id) {
        return goalRepository.findById(id)
                .orElseThrow(() -> new BusinessException(
                        "Caixinha não encontrada",
                        HttpStatus.NOT_FOUND
                ));
    }
}
