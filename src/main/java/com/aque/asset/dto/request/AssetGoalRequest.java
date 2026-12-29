package com.aque.asset.dto.request;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.util.List;
import java.util.UUID;

// null goalId means "not for any goal"
public record AssetGoalRequest(
        @NotEmpty(message = "Informe os ativos") List<@NotNull(message = "Ativo inválido") UUID> assetIds,
        UUID goalId
) {
}
