package com.aque.goal;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface GoalLinkRepository extends JpaRepository<GoalLink, String> {

    List<GoalLink> findByGoalIdIsNotNull();

    void deleteByGoalId(UUID goalId);
}
