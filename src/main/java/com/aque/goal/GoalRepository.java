package com.aque.goal;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.UUID;

public interface GoalRepository extends JpaRepository<Goal, UUID> {

    // active ones have no date and come first; completed ones newest first
    @Query("SELECT g FROM Goal g ORDER BY g.completedAt DESC NULLS FIRST, g.position")
    List<Goal> findAllForListing();

    List<Goal> findByCompletedAtIsNull();

    @Query("SELECT COALESCE(MAX(g.position), 0) + 1 FROM Goal g")
    int nextPosition();
}
