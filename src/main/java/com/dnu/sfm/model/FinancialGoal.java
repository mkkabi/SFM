package com.dnu.sfm.model;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * A financial goal defined in <b>today's purchasing power</b> (real terms):
 * the user states how much money the goal costs at the moment of creation
 * (e.g., "an apartment costs 1,000,000 UAH today") and by which target date
 * the goal should be achieved. Because the target amount is anchored to the
 * purchasing power of {@link #createdAt}, a later planning step can project
 * it onto the target date by applying inflation, while progress tracking
 * compares it against the <b>current</b> money stored in the linked accounts.
 * <p>
 * The actual saving progress is tracked through {@link GoalAccountAllocation}
 * rows: each allocation links this goal to an existing {@link Account}
 * ({@link CashAccount}, {@link DepositAccount} or {@link PreciousMetalAccount})
 * and declares what percentage of that account's current value counts toward
 * the goal. One account can back several goals (e.g., 60% to a retirement
 * fund and 40% to a car purchase); the invariant that the shares of one
 * account never exceed 100.0000% is enforced by the service layer using
 * {@code GoalAccountAllocationRepository#sumAllocationPercentByAccountId}.
 * <p>
 * The {@link #version} column enables optimistic locking (matching
 * {@link Account}): goal edits and allocation changes surface conflicting
 * concurrent updates as {@code OptimisticLockingFailureException}.
 */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(
        name = "financial_goals",
        indexes = {
                @Index(name = "idx_financial_goals_status_target_date", columnList = "status, target_date"),
                @Index(name = "idx_financial_goals_currency_status", columnList = "currency, status")
        }
)
public class FinancialGoal {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /**
     * Short user-facing name of the goal (e.g., "Retirement Fund",
     * "Apartment Purchase"). Mandatory and non-blank.
     */
    @Column(nullable = false, length = 100)
    private String name;

    /**
     * Optional free-text description of the goal (max 500 characters).
     */
    @Column(length = 500)
    private String description;

    /**
     * Target cost expressed in <b>today's purchasing power</b> at
     * {@link #createdAt} (e.g., 1000000.0000). This is the real-terms anchor:
     * the nominal amount needed on {@link #targetDate} is projected from it
     * by applying inflation between the two dates.
     */
    @Column(name = "target_amount_today", nullable = false, precision = 19, scale = 4)
    private BigDecimal targetAmountToday;

    /**
     * Currency in which the goal's purchasing power is measured
     * (UAH, USD or EUR). Must match the currency of the accounts whose value
     * is compared against the target during progress tracking.
     */
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 3)
    private Currency currency;

    /**
     * Baseline date (t = 0) at which "current money" purchasing power was
     * anchored; inflation projections start from this date.
     */
    @Column(name = "created_at", nullable = false)
    private LocalDate createdAt;

    /**
     * Deadline by which the goal should be achieved; strictly after
     * {@link #createdAt} (a goal with no time horizon cannot be planned for).
     */
    @Column(name = "target_date", nullable = false)
    private LocalDate targetDate;

    /**
     * Lifecycle state of the goal; every new goal starts as
     * {@link GoalStatus#ACTIVE}. Changed explicitly by the user.
     */
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private GoalStatus status = GoalStatus.ACTIVE;

    /**
     * Optimistic locking version: guards goal edits and allocation changes
     * against lost updates when two operations touch the same goal
     * concurrently. Conflicts surface as
     * {@code OptimisticLockingFailureException}, handled by GlobalExceptionHandler.
     */
    @Version
    @Column(name = "version")
    private Long version;

    /**
     * Accounts backing this goal with their percentage shares. The goal side
     * is the inverse side ({@code mappedBy}), so the owning
     * {@link GoalAccountAllocation#goal} foreign key always wins; cascading
     * persist/remove keeps the allocations alive with their goal, and
     * orphanRemoval deletes rows detached from the list.
     */
    @OneToMany(mappedBy = "goal", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("id ASC")
    private List<GoalAccountAllocation> allocations = new ArrayList<>();

    /**
     * Creates a new, active financial goal anchored to today's purchasing
     * power.
     *
     * @param name              short goal name, must be non-blank
     * @param description       optional free-text description (may be null)
     * @param targetAmountToday target cost in today's purchasing power, must
     *                          be strictly positive
     * @param currency          purchasing-power currency, must be non-null
     * @param createdAt         baseline date (t = 0) of the purchasing power,
     *                          must be non-null
     * @param targetDate        deadline, must be strictly after createdAt
     * @throws IllegalArgumentException if the name is blank, the target amount
     *         is not strictly positive, the currency or baseline date is
     *         missing, or the target date is not strictly after the baseline
     *         date - so a nonsensical goal can never be persisted
     */
    public FinancialGoal(String name,
                         String description,
                         BigDecimal targetAmountToday,
                         Currency currency,
                         LocalDate createdAt,
                         LocalDate targetDate) {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("Goal name must not be blank.");
        }
        if (targetAmountToday == null || targetAmountToday.signum() <= 0) {
            throw new IllegalArgumentException("Target amount must be strictly positive.");
        }
        if (currency == null) {
            throw new IllegalArgumentException("Goal currency must not be null.");
        }
        if (createdAt == null) {
            throw new IllegalArgumentException("Goal creation (baseline) date must not be null.");
        }
        if (targetDate == null || !targetDate.isAfter(createdAt)) {
            throw new IllegalArgumentException("Target date must be strictly after the creation date.");
        }

        this.name = name;
        this.description = description;
        this.targetAmountToday = targetAmountToday;
        this.currency = currency;
        this.createdAt = createdAt;
        this.targetDate = targetDate;
        this.status = GoalStatus.ACTIVE;
    }

    /**
     * Read-only view of the accounts backing this goal with their percentage
     * shares; use {@link #addAllocation(GoalAccountAllocation)} and
     * {@link #removeAllocation(GoalAccountAllocation)} to keep both sides of
     * the bidirectional relationship in sync.
     */
    public List<GoalAccountAllocation> getAllocations() {
        return Collections.unmodifiableList(allocations);
    }

    /**
     * Links an account allocation to this goal and keeps both sides of the
     * bidirectional relationship in sync, so the cascade can persist the new
     * allocation together with the goal.
     *
     * @param allocation allocation row referencing this goal; must not be null
     */
    public void addAllocation(GoalAccountAllocation allocation) {
        if (allocation == null) {
            throw new IllegalArgumentException("Allocation must not be null.");
        }
        allocations.add(allocation);
        allocation.setGoal(this);
    }

    /**
     * Detaches an allocation from this goal; with orphanRemoval the deleted
     * row is removed from {@code goal_account_allocations} on flush.
     *
     * @param allocation allocation currently linked to this goal
     * @return true if the allocation was linked to this goal and got removed
     */
    public boolean removeAllocation(GoalAccountAllocation allocation) {
        boolean removed = allocations.remove(allocation);
        if (removed) {
            allocation.setGoal(null);
        }
        return removed;
    }

    /**
     * Convenience label for logs and messages, e.g. "FinancialGoal 'Retirement Fund'".
     */
    public String describe() {
        return getClass().getSimpleName() + " '" + getName() + "'";
    }

    @Override
    public String toString() {
        return "FinancialGoal{" +
                "id=" + id +
                ", name='" + name + '\'' +
                ", targetAmountToday=" + targetAmountToday +
                ", currency=" + currency +
                ", createdAt=" + createdAt +
                ", targetDate=" + targetDate +
                ", status=" + status +
                ", version=" + version +
                '}';
    }
}
