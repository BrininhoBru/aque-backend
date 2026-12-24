package com.aque.asset.dto.response;

import java.math.BigDecimal;
import java.util.List;

/**
 * @param totalValue soma do {@code currentValue} gravado na conexão; zero quando FAILED
 * @param error      código curto da falha ({@code code} da Pluggy, {@code PERSON_NOT_FOUND},
 *                   {@code PLUGGY_UNAVAILABLE}...); null quando SUCCESS
 */
public record ConnectionSyncResult(
        String institution,
        Status status,
        int imported,
        BigDecimal totalValue,
        List<IgnoredPosition> ignored,
        String error
) {

    public enum Status {
        SUCCESS,
        FAILED
    }

    public static ConnectionSyncResult success(String institution, int imported, BigDecimal totalValue,
                                               List<IgnoredPosition> ignored) {
        return new ConnectionSyncResult(institution, Status.SUCCESS, imported, totalValue, ignored, null);
    }

    public static ConnectionSyncResult failed(String institution, String error) {
        return new ConnectionSyncResult(institution, Status.FAILED, 0, BigDecimal.ZERO, List.of(), error);
    }
}
