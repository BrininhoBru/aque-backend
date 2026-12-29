package com.aque.asset;

import com.aque.person.Person;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

@Entity
@Table(name = "assets")
@Getter
@Setter
@NoArgsConstructor
public class Asset {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(nullable = false)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private AssetType type;

    @Column(name = "current_value", nullable = false)
    private BigDecimal currentValue;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private AssetSource source;

    // institution, pluggyItemId, externalId, originalValue, subtype, quantity, purchaseDate e
    // valueDate só existem em ativo vindo da Pluggy; nulos em ativo MANUAL
    @Column(name = "institution")
    private String institution;

    @Column(name = "pluggy_item_id")
    private String pluggyItemId;

    // id da Pluggy (investimento ou conta): estável entre sincronizações, ao contrário do id do ativo
    @Column(name = "external_id")
    private String externalId;

    // valor aplicado; a Pluggy só informa em renda fixa
    @Column(name = "original_value")
    private BigDecimal originalValue;

    @Column(name = "subtype")
    private String subtype;

    @Column(name = "quantity")
    private BigDecimal quantity;

    @Column(name = "purchase_date")
    private LocalDate purchaseDate;

    @Column(name = "value_date")
    private LocalDate valueDate;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "person_id")
    private Person person;

    // key of the goal link: the Pluggy id survives syncs, the row id doesn't
    public String linkKey() {
        return externalId != null ? externalId : id.toString();
    }
}
