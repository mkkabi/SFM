package com.dnu.sfm.dto;

import com.dnu.sfm.model.Currency;

import java.math.BigDecimal;

/**
 * View-layer detail row of one account allocation backing a financial goal:
 * the account, its share and its value expressed in the <b>goal's currency</b>.
 * <p>
 * The valuation follows the portfolio conventions exactly: cash and deposit
 * accounts count their principal ({@code Account.balance}) - deposit interest
 * is stored separately in {@code DepositAccount.accruedInterest} and is never
 * part of the value - and precious metal accounts are valued by their physical
 * weight ({@code totalWeightGrams} x the latest stored NBU accounting price
 * per gram), not by their recorded purchase-time balance. Foreign-currency
 * values are converted via the UAH cross rate.
 * <p>
 * An account that cannot be valued (missing NBU rate, missing metal price)
 * is still listed - the row simply carries {@code null} monetary fields so
 * the view can explain what data is missing; totals never include partial,
 * misleading sums.
 *
 * @param accountId                     primary key of the backing account
 * @param accountName                   user-facing account name
 * @param accountType                   display label of the account kind
 *                                      ("Cash", "Deposit", "Gold", "Silver")
 * @param accountCurrency               currency the account itself is
 *                                      denominated in
 * @param allocationPercent             share of the account's value counted
 *                                      toward the goal (100.0000 = whole
 *                                      account), as stored
 * @param rawAccountValueInGoalCurrency the <b>whole</b> account's current
 *                                      value converted into the goal's
 *                                      currency, or {@code null} when the
 *                                      account cannot be valued
 * @param allocatedValueInGoalCurrency  {@code rawAccountValueInGoalCurrency x allocationPercent/100}
 *                                      - the part of the account that counts
 *                                      toward the goal, or {@code null} when
 *                                      the account cannot be valued
 */
public record GoalAllocationDetailDto(
        Long accountId,
        String accountName,
        String accountType,
        Currency accountCurrency,
        BigDecimal allocationPercent,
        BigDecimal rawAccountValueInGoalCurrency,
        BigDecimal allocatedValueInGoalCurrency) {
}
