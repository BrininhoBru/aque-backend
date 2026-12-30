package com.aque.asset.dto.response;

import com.aque.asset.Asset;
import com.aque.asset.AssetSource;
import com.aque.asset.AssetType;
import com.aque.asset.GoalStatus;
import com.aque.goal.GoalLink;
import com.aque.person.dto.response.PersonResponse;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

public record AssetResponse(
        UUID id,
        String name,
        AssetType type,
        BigDecimal currentValue,
        AssetSource source,
        String institution,
        String subtype,
        BigDecimal quantity,
        LocalDate purchaseDate,
        LocalDate valueDate,
        PersonResponse person,
        GoalStatus goalStatus,
        UUID goalId
) {
    // link is null when the asset was never answered
    public static AssetResponse from(Asset asset, GoalLink link) {
        UUID goalId = link != null ? link.getGoalId() : null;
        GoalStatus goalStatus = link == null ? GoalStatus.PENDING
                : goalId == null ? GoalStatus.DISMISSED : GoalStatus.LINKED;
        return new AssetResponse(
                asset.getId(),
                asset.getName(),
                asset.getType(),
                asset.getCurrentValue(),
                asset.getSource(),
                asset.getInstitution(),
                asset.getSubtype(),
                asset.getQuantity(),
                asset.getPurchaseDate(),
                asset.getValueDate(),
                asset.getPerson() != null ? PersonResponse.from(asset.getPerson()) : null,
                goalStatus,
                goalId
        );
    }
}
