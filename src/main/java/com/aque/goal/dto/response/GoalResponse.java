package com.aque.goal.dto.response;

import com.aque.goal.Goal;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

public record GoalResponse(
        UUID id,
        String name,
        BigDecimal targetAmount,
        LocalDate targetDate,
        BigDecimal savedAmount,
        BigDecimal remainingAmount,
        BigDecimal monthlyAmount,
        LocalDate completedAt
) {
    public static GoalResponse from(Goal goal, BigDecimal savedAmount, LocalDate today) {
        BigDecimal remaining = goal.getTargetAmount() == null
                ? null
                : goal.getTargetAmount().subtract(savedAmount).max(BigDecimal.ZERO);

        return new GoalResponse(
                goal.getId(),
                goal.getName(),
                goal.getTargetAmount(),
                goal.getTargetDate(),
                savedAmount,
                remaining,
                monthlyAmount(remaining, goal.getTargetDate(), today),
                goal.getCompletedAt() == null ? null : goal.getCompletedAt().toLocalDate()
        );
    }

    // no yield projection; a deadline in the current month counts as one month
    private static BigDecimal monthlyAmount(BigDecimal remaining, LocalDate targetDate, LocalDate today) {
        if (remaining == null || targetDate == null || targetDate.isBefore(today)) {
            return null;
        }
        long months = Math.max(1, ChronoUnit.MONTHS.between(YearMonth.from(today), YearMonth.from(targetDate)));
        return remaining.divide(BigDecimal.valueOf(months), 2, RoundingMode.CEILING);
    }
}
