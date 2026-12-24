package com.aque.asset.dto.response;

import java.time.LocalDateTime;
import java.util.List;

/** Resultado de uma sincronização com a Pluggy: uma entrada por conexão, na ordem da configuração. */
public record AssetSyncResponse(LocalDateTime syncedAt, List<ConnectionSyncResult> connections) {
}
