package com.aque.asset;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

public interface AssetRepository extends JpaRepository<Asset, UUID> {

    List<Asset> findByPersonId(UUID personId);

    @Modifying
    @Query("DELETE FROM Asset a WHERE a.source = :source AND a.pluggyItemId = :pluggyItemId")
    void deleteBySourceAndPluggyItemId(@Param("source") AssetSource source, @Param("pluggyItemId") String pluggyItemId);

    @Query("SELECT COALESCE(SUM(a.currentValue), 0) FROM Asset a")
    BigDecimal sumCurrentValue();
}
