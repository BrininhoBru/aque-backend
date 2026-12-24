package com.aque.asset.dto.response;

/** Posição da Pluggy que a sincronização não gravou, com o motivo. */
public record IgnoredPosition(String name, Reason reason) {

    public enum Reason {
        WITHDRAWN,
        ZERO_BALANCE,
        STALE,
        CREDIT_ACCOUNT
    }
}
