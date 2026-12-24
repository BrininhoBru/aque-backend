package com.aque.pluggy;

import lombok.Getter;

/**
 * Falha ao falar com a Pluggy. Carrega só um código curto (o {@code code} da Pluggy,
 * {@code HTTP_<status>} ou {@code PLUGGY_UNAVAILABLE}): nunca o corpo da resposta, a apiKey
 * ou o secret, nem a exceção original como causa — o corpo dela pode ecoar qualquer um deles.
 */
@Getter
public class PluggyException extends RuntimeException {

    public static final String UNAVAILABLE = "PLUGGY_UNAVAILABLE";

    private final String code;

    public PluggyException(String code) {
        super(code);
        this.code = code;
    }
}
