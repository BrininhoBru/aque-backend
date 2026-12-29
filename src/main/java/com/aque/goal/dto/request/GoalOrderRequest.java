package com.aque.goal.dto.request;

import jakarta.validation.constraints.NotEmpty;

import java.util.List;
import java.util.UUID;

public record GoalOrderRequest(
        @NotEmpty(message = "Informe as caixinhas na nova ordem") List<UUID> goalIds
) {
}
