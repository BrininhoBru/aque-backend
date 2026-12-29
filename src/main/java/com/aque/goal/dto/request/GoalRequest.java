package com.aque.goal.dto.request;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDate;

public record GoalRequest(
        @NotBlank(message = "Nome é obrigatório")
        @Size(max = 100, message = "Nome deve ter no máximo 100 caracteres")
        @Pattern(regexp = "\\P{Cc}*", message = "Nome não pode ter caracteres de controle") String name,
        @DecimalMin(value = "0.0", inclusive = false, message = "Valor alvo deve ser maior que zero")
        @Digits(integer = 13, fraction = 2, message = "Valor alvo aceita até 13 dígitos e 2 casas decimais")
        BigDecimal targetAmount,
        LocalDate targetDate
) {
    // keeps out dates the database or the clients can't represent; past dates are fine
    @AssertTrue(message = "Data alvo deve estar entre os anos 1900 e 2999")
    public boolean isTargetDateInRange() {
        return targetDate == null || (targetDate.getYear() >= 1900 && targetDate.getYear() <= 2999);
    }
}
