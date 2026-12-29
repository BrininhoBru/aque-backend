package com.aque.pluggy;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.math.BigDecimal;

/** Conta como a Pluggy devolve em {@code GET /accounts}, só com os campos usados. */
@JsonIgnoreProperties(ignoreUnknown = true)
public record PluggyAccount(String id, String type, String subtype, String name, BigDecimal balance) {
}
