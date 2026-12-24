package com.aque.pluggy;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;

/** Estado da última sincronização de uma conexão; a lista de conexões vem de PLUGGY_ITEM_IDS. */
@Entity
@Table(name = "pluggy_connections")
@Getter
@Setter
@NoArgsConstructor
public class PluggyConnection {

    @Id
    @Column(name = "item_id")
    private String itemId;

    @Column(nullable = false)
    private String institution;

    @Column(name = "last_attempt_at")
    private LocalDateTime lastAttemptAt;

    @Column(name = "last_success_at")
    private LocalDateTime lastSuccessAt;

    @Column(name = "last_error")
    private String lastError;
}
