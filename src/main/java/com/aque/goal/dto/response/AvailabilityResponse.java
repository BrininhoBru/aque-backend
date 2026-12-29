package com.aque.goal.dto.response;

import java.math.BigDecimal;

public record AvailabilityResponse(
        int year,
        int month,
        BigDecimal leftover,
        BigDecimal saved,
        BigDecimal pendingExpenses,
        BigDecimal available
) {
}
