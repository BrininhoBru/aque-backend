package com.aque.goal;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.UUID;

public interface GoalRepository extends JpaRepository<Goal, UUID> {

    List<Goal> findAllByOrderByPosition();

    List<Goal> findByCompletedAtIsNull();

    @Query("SELECT COALESCE(MAX(g.position), 0) + 1 FROM Goal g")
    int nextPosition();
}
