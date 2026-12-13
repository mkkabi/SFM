package com.dnu.sfm.repository;

import com.dnu.sfm.model.Currency;
import com.dnu.sfm.model.FinancialGoal;
import com.dnu.sfm.model.GoalStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

/**
 * Persistence access to {@link FinancialGoal} rows.
 * <p>
 * Beyond the derived finders (sorted by target date - the natural ordering of
 * the goals list), the fetch-join queries {@link #findAllWithAllocations()}
 * and {@link #findByIdWithAllocations(Long)} load a goal together with its
 * {@code GoalAccountAllocation}s and backing {@code Account}s in one query.
 * They exist because the application runs with {@code spring.jpa.open-in-view=false}:
 * lazy associations must be resolved inside the repository/transaction
 * boundary, otherwise the view layer would hit a
 * {@code LazyInitializationException}.
 */
@Repository
public interface FinancialGoalRepository extends JpaRepository<FinancialGoal, Long> {

    /**
     * All goals ordered by their deadline, soonest first - the natural
     * ordering of the goals overview.
     */
    List<FinancialGoal> findAllByOrderByTargetDateAsc();

    /**
     * Goals in one lifecycle state ({@link GoalStatus#ACTIVE} for the working
     * views, {@link GoalStatus#ARCHIVED} for history), soonest deadline first.
     */
    List<FinancialGoal> findByStatusOrderByTargetDateAsc(GoalStatus status);

    /**
     * Goals measured in one currency and in one lifecycle state, soonest
     * deadline first - the currency-filtered planning views.
     */
    List<FinancialGoal> findByCurrencyAndStatusOrderByTargetDateAsc(Currency currency, GoalStatus status);

    /**
     * All goals with their {@code GoalAccountAllocation}s and backing
     * accounts eagerly fetched in a single query, ordered by target date.
     * Use instead of {@link #findAllByOrderByTargetDateAsc()} wherever the
     * allocations and their accounts are read after the transaction has
     * ended (goal overview with saved-so-far progress).
     */
    @Query("""
            SELECT DISTINCT g
            FROM FinancialGoal g
            LEFT JOIN FETCH g.allocations a
            LEFT JOIN FETCH a.account
            ORDER BY g.targetDate ASC
            """)
    List<FinancialGoal> findAllWithAllocations();

    /**
     * One goal with its {@code GoalAccountAllocation}s and backing accounts
     * eagerly fetched in a single query - the goal detail view under
     * {@code spring.jpa.open-in-view=false}.
     *
     * @param id primary key of the goal
     * @return the goal with its allocations preloaded, or empty if absent
     */
    @Query("""
            SELECT DISTINCT g
            FROM FinancialGoal g
            LEFT JOIN FETCH g.allocations a
            LEFT JOIN FETCH a.account
            WHERE g.id = :id
            """)
    Optional<FinancialGoal> findByIdWithAllocations(@Param("id") Long id);
}
