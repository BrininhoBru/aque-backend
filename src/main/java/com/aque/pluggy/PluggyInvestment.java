package com.aque.pluggy;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.math.BigDecimal;

/**
 * Investimento como a Pluggy devolve em {@code GET /investments}, só com os campos usados.
 * {@code balance} é o valor líquido de IR/IOF (bate com o app do banco); o {@code amount}
 * bruto fica de fora de propósito. Datas vêm como data-hora ISO e só a parte de data importa.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record PluggyInvestment(
        String id,
        String name,
        String code,
        String type,
        String subtype,
        BigDecimal balance,
        BigDecimal quantity,
        String status,
        String date,
        String purchaseDate,
        BigDecimal amountOriginal
) {
}
