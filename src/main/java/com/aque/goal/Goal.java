package com.aque.goal;

import com.aque.exception.BusinessException;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.DynamicUpdate;
import org.springframework.http.HttpStatus;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;

@Entity
@Table(name = "goals")
@Getter
@Setter
@NoArgsConstructor
// writes only the changed columns: an edit or reorder that overlaps the completion must not reopen the goal
@DynamicUpdate
public class Goal {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(nullable = false)
    private String name;

    @Column(name = "target_amount")
    private BigDecimal targetAmount;

    @Column(name = "target_date")
    private LocalDate targetDate;

    @Column(nullable = false)
    private int position;

    // null = active; the time orders goals completed on the same day
    @Column(name = "completed_at")
    private LocalDateTime completedAt;

    // a completed goal is history: it can only be deleted
    public void requireActive() {
        if (completedAt != null) {
            throw new BusinessException("Caixinha já concluída", HttpStatus.CONFLICT);
        }
    }
}
