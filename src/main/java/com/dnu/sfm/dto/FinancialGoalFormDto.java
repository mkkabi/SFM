package com.dnu.sfm.dto;

import com.dnu.sfm.model.Currency;
import com.dnu.sfm.model.FinancialGoal;
import com.dnu.sfm.model.GoalStatus;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * Inbound form payload for creating and updating a {@link FinancialGoal}.
 * The target amount is expressed in <b>today's purchasing power</b> (real
 * terms) exactly like {@link FinancialGoal#getTargetAmountToday()}; the
 * service layer projects it onto the target date by applying inflation.
 * <p>
 * {@code allocations} carries the <b>full desired allocation list</b>: on
 * update, an account missing from the list is detached from the goal
 * (orphanRemoval) and listed accounts are written as an upsert of the
 * (goal, account) row. The service layer validates that every account's
 * combined shares across all goals stay at or below 100.0000% before
 * persisting anything.
 *
 * @param name              short user-facing goal name (mandatory, non-blank,
 *                          max 100 characters)
 * @param description       optional free-text description (max 500
 *                          characters; blank is normalized to {@code null})
 * @param targetAmountToday target cost in today's purchasing power, must be
 *                          strictly positive (e.g. 1000000.0000)
 * @param currency          purchasing-power currency (UAH, USD or EUR); the
 *                          currency all progress figures are expressed in
 * @param targetDate        deadline, must be strictly after the goal's
 *                          baseline date (today for a new goal,
 *                          {@code createdAt} for an update)
 * @param status            desired lifecycle state; {@code null} keeps the
 *                          default (ACTIVE on create) / the stored state (on
 *                          update)
 * @param allocations       the full list of backing account shares, may be
 *                          empty (an unbacked goal simply has nothing saved
 *                          toward it yet); never {@code null} entries
 */
public record FinancialGoalFormDto(
        String name,
        String description,
        BigDecimal targetAmountToday,
        Currency currency,
        LocalDate targetDate,
        GoalStatus status,
        List<AccountAllocationInput> allocations) {

    /**
     * One requested (account, share) pair of the form: what percentage of
     * that account's current value counts toward the goal.
     *
     * @param accountId         primary key of the backing
     *                          {@link com.dnu.sfm.model.Account}; unknown ids
     *                          fail with
     *                          {@link com.dnu.sfm.exception.AccountNotFoundException}
     * @param allocationPercent share as a percentage (100 = the whole
     *                          account), must be within the open interval
     *                          (0, 100]; normalized to the stored scale of 4
     *                          decimal digits
     */
    public record AccountAllocationInput(Long accountId, BigDecimal allocationPercent) {
    }
}
