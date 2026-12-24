package com.aque.asset.dto.response;

import com.aque.pluggy.PluggyConnection;

import java.time.LocalDateTime;

public record PluggyConnectionResponse(
        String institution,
        LocalDateTime lastAttemptAt,
        LocalDateTime lastSuccessAt,
        String lastError
) {
    // institution vem da configuração, não da tabela: é ela que o usuário reconhece hoje
    public static PluggyConnectionResponse from(String institution, PluggyConnection connection) {
        if (connection == null) {
            return new PluggyConnectionResponse(institution, null, null, null);
        }
        return new PluggyConnectionResponse(institution, connection.getLastAttemptAt(),
                connection.getLastSuccessAt(), connection.getLastError());
    }
}
