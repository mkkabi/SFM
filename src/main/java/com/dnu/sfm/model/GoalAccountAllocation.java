package com.dnu.sfm.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;

/**
 * Links a {@link FinancialGoal} to an existing {@link Account}
 * ({@link CashAccount}, {@link DepositAccount} or {@link PreciousMetalAccount})
 * and declares what percentage of that account's current value counts toward
 * the goal - the tracking mechanism for "how much has been saved toward this
 * goal in current money".
 * <p>
 * One account may back several goals at once: e.g., 60.0000% of a deposit
 * counts toward "Retirement Fund" and the remaining 40.0000% toward
 * "Apartment Purchase". The pair (goal, account) is therefore unique
 * ({@code uk_goal_account_allocation}): adjusting the split updates the
 * allocation row in place instead of adding a second row. The service layer
 * enforces the complementary invariant - the shares of one account across all
 * goals never exceed 100.0000% - using
 * {@code GoalAccountAllocationRepository#sumAllocationPercentByAccountId}.
 * <p>
 * Both references are lazy many-to-ones so goal listings can be loaded
 * without pulling every backing account, and the fetch-join queries on
 * {@code FinancialGoalRepository} fetch them explicitly in a single query
 * (required under {@code spring.jpa.open-in-view=false}).
 * <p>
 * Note on the unique constraint: SQLite has no {@code ALTER TABLE ADD
 * CONSTRAINT}, and the community dialect's schema exporter therefore skips
 * {@code @UniqueConstraint} silently (the same applies to the unique keys of
 * the pre-existing stat-bureau/nbu tables). Until the project gains a
 * SQLite-tailored exporter, duplicate protection in production rests on the
 * service layer's lookup-first upsert via
 * {@code findByGoalIdAndAccountId} (safe by construction under the
 * single-connection Hikari pool); the repository test additionally applies
 * the equivalent {@code CREATE UNIQUE INDEX} and verifies the database
 * rejects a duplicate pair for real.
 */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(
        name = "goal_account_allocations",
        indexes = {
                @Index(name = "idx_goal_account_allocations_goal", columnList = "goal_id"),
                @Index(name = "idx_goal_account_allocations_account", columnList = "account_id")
        },
        uniqueConstraints = {
                @UniqueConstraint(
                        name = "uk_goal_account_allocation",
                        columnNames = {"goal_id", "account_id"}
                )
        }
)
public class GoalAccountAllocation {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /**
     * The goal this allocation contributes to. Owning side of the
     * bidirectional relationship with {@link FinancialGoal},
     * therefore mandatory.
     */
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "goal_id", nullable = false)
    private FinancialGoal goal;

    /**
     * The account whose current value backs the goal (any concrete
     * {@link Account} subclass). Mandatory; an account's value is multiplied
     * by {@link #allocationPercent} to compute the saved amount.
     */
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "account_id", nullable = false)
    private Account account;

    /**
     * Share of the account's current value counted toward the goal, as a
     * percentage (100.0000 = the whole account, 60.0000 = 60%). Strictly
     * positive and never above 100; defaults to the full account.
     */
    @Min(value = 1, message = "{v.goal.alloc.min}")
    @Max(value = 100, message = "{v.goal.alloc.max}")
    @Digits(integer = 3, fraction = 0, message = "{v.goal.alloc.integer}")
    @Column(name = "allocation_percent", nullable = false, precision = 3, scale = 0)
    private BigDecimal allocationPercent = new BigDecimal("100");
//    private BigDecimal allocationPercent = new BigDecimal("100.0000");

    /**
     * Date the account was assigned to the goal (backdated entries are
     * allowed); the anchor for "saved since" statements in progress views.
     */
    @Column(name = "assigned_at", nullable = false)
    private LocalDate assignedAt;

    /**
     * Creates an allocation assigning a percentage share of an account's
     * current value to a goal.
     *
     * @param goal              goal receiving the share, must be non-null
     * @param account           account backing the goal, must be non-null
     * @param allocationPercent share as a percentage, must be strictly
     *                          positive and at most 100; normalized to the
     *                          stored scale of 4 decimal digits
     * @param assignedAt        assignment date, must be non-null
     * @throws IllegalArgumentException if the goal, account or assignment
     *         date is missing, or the percentage is not within the open
     *         interval (0, 100] - so a share can never overbook an account
     */
    public GoalAccountAllocation(FinancialGoal goal,
                                 Account account,
                                 BigDecimal allocationPercent,
                                 LocalDate assignedAt) {
        if (goal == null) {
            throw new IllegalArgumentException("Allocation goal must not be null.");
        }
        if (account == null) {
            throw new IllegalArgumentException("Allocation account must not be null.");
        }
        if (allocationPercent == null || allocationPercent.signum() <= 0) {
            throw new IllegalArgumentException("Allocation percentage must be strictly positive.");
        }
        if (allocationPercent.compareTo(new BigDecimal("100")) > 0) {
            throw new IllegalArgumentException("Allocation percentage cannot exceed 100.");
        }
        if (assignedAt == null) {
            throw new IllegalArgumentException("Assignment date must not be null.");
        }

        this.goal = goal;
        this.account = account;
//        this.allocationPercent = allocationPercent.setScale(4, RoundingMode.HALF_UP);
        this.allocationPercent = allocationPercent.setScale(0, RoundingMode.HALF_UP);
        this.assignedAt = assignedAt;
    }

    @Override
    public String toString() {
        return "GoalAccountAllocation{" +
                "id=" + id +
                ", goalId=" + (goal != null ? goal.getId() : null) +
                ", accountId=" + (account != null ? account.getId() : null) +
                ", allocationPercent=" + allocationPercent +
                ", assignedAt=" + assignedAt +
                '}';
    }
}
