package com.aque.goal;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.util.UUID;

/**
 * The household's answer about one asset, keyed by {@code Asset.linkKey()}: a goal, or none
 * ("not for any goal"). Assets without a row were never answered.
 */
@Entity
@Table(name = "goal_links")
@Getter
@NoArgsConstructor
@AllArgsConstructor
public class GoalLink {

    @Id
    @Column(name = "asset_key")
    private String assetKey;

    @Column(name = "goal_id")
    private UUID goalId;
}
