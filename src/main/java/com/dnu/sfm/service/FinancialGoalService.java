package com.dnu.sfm.service;

import com.dnu.sfm.dto.FinancialGoalFormDto;
import com.dnu.sfm.dto.GoalProgressDto;
import com.dnu.sfm.exception.GoalNotFoundException;

import java.math.BigDecimal;
import java.util.List;

/**
 * Public API of the financial-goal feature, Stage 2: CRUD orchestration plus
 * the purchasing-power projection of every goal.
 * <p>
 * The implementation splits responsibilities so that <b>remote API calls
 * never run inside a database transaction</b> (the project-wide rule that
 * keeps no SQLite connection busy while waiting on an external service):
 * goal writes are delegated to the transactional
 * {@code FinancialGoalStore} bean, and the progress projection - which may
 * reach the inflation/rate providers - runs transaction-free on top of
 * fetch-join repository reads. Inflation and exchange-rate lookups degrade
 * gracefully: missing data surfaces as {@code null} fields instead of errors
 * or substituted values.
 * <p>
 * All monetary figures are expressed in the goal's own currency and follow
 * the portfolio valuation conventions: account principal only (deposit
 * interest is never counted), precious metals valued by weight at the latest
 * stored NBU accounting price per gram, UAH-based cross-rate conversion.
 */
public interface FinancialGoalService {

    /**
     * Creates a goal from the form (see
     * {@link FinancialGoalFormDto} for the field contract) and returns its
     * freshly projected progress. The new goal's baseline date is today.
     *
     * @param form validated form payload; {@code allocations} is the full
     *             desired allocation list
     * @return the progress snapshot of the persisted goal
     * @throws IllegalArgumentException if a form field violates its contract
     *                                  (blank/oversized name, non-positive
     *                                  target amount, missing currency,
     *                                  target date not strictly in the
     *                                  future, allocation percentage outside
     *                                  (0, 100], duplicate account in the
     *                                  list)
     * @throws com.dnu.sfm.exception.AccountNotFoundException if an allocation
     *                                  references an unknown account
     * @throws IllegalStateException if an allocation would overbook its
     *                                  account (combined shares across all
     *                                  goals above 100.0000%)
     */
    GoalProgressDto createGoal(FinancialGoalFormDto form);

    /**
     * Updates an existing goal's fields and replaces its allocation list
     * with the form's full list (accounts missing from the list are
     * detached), then returns the refreshed progress snapshot. Optimistic
     * locking via the goal's {@code version} surfaces concurrent edits as
     * {@code OptimisticLockingFailureException}.
     *
     * @param id   primary key of the goal to update
     * @param form the full desired state of the goal
     * @return the progress snapshot of the updated goal
     * @throws GoalNotFoundException if no goal exists for the id
     * @throws IllegalArgumentException if a form field violates its contract
     *                                  (target date must be strictly after
     *                                  the goal's creation date; changing the
     *                                  target amount re-anchors the
     *                                  purchasing-power baseline to the edit
     *                                  date)
     * @throws com.dnu.sfm.exception.AccountNotFoundException if an allocation
     *                                  references an unknown account
     * @throws IllegalStateException if an allocation would overbook its
     *                                  account after excluding this goal's
     *                                  own current share
     */
    GoalProgressDto updateGoal(Long id, FinancialGoalFormDto form);

    /**
     * Deletes a goal together with its allocation rows (cascade). The
     * backing accounts are untouched.
     *
     * @param id primary key of the goal to delete
     * @throws GoalNotFoundException if no goal exists for the id
     */
    void deleteGoal(Long id);

    /**
     * Full progress snapshot of one goal: metadata, the real-money summary,
     * per-account allocation valuation, inflation scenario projections and
     * the multi-year trajectory (see {@link GoalProgressDto} for the
     * nullability contract).
     *
     * @param id primary key of the goal
     * @return the progress snapshot
     * @throws GoalNotFoundException if no goal exists for the id
     */
    GoalProgressDto getGoalProgress(Long id);

    /**
     * Progress snapshot of every goal, ordered by target date (soonest
     * first). Shared valuation context (exchange rates, metal prices) is
     * loaded once for the whole list.
     *
     * @return one snapshot per goal, never {@code null}; empty when no goals
     *         exist
     */
    List<GoalProgressDto> getAllGoalProgress();

    /**
     * How much of an account's value is still free for goal allocations:
     * {@code 100.0000 - (sum of the account's allocation percentages across
     * all goals, excluding excludeGoalId)}.
     *
     * @param accountId     primary key of the account
     * @param excludeGoalId goal whose own share of this account should be
     *                      ignored (used when that goal is about to change
     *                      its allocation); may be {@code null} to count
     *                      every goal
     * @return the still-allocatable percentage with a scale of 4; may be
     *         negative only if stored data already violates the overbooking
     *         invariant
     * @throws com.dnu.sfm.exception.AccountNotFoundException if the account
     *                                  does not exist
     */
    BigDecimal getRemainingAllocatablePercent(Long accountId, Long excludeGoalId);
}
