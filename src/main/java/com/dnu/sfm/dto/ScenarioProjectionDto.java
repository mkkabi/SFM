package com.dnu.sfm.dto;

import java.math.BigDecimal;

/**
 * Purchasing-power projection of one inflation scenario over the remaining
 * horizon of a financial goal. All monetary fields are expressed in the
 * goal's currency and rounded to 2 decimals; the horizon is
 * {@code n = max(0, days(today, targetDate)) / 365} (Actual/365).
 * <p>
 * The three scenarios come from the goal currency's bootstrap inflation
 * estimate: <b>Expected</b> applies the sample mean, <b>Pessimistic</b> the
 * upper confidence bound (highest inflation - the target costs the most and
 * idle savings erode the fastest) and <b>Optimistic</b> the lower bound.
 * Note that this mapping is the inverse of the home-page "savings future
 * value" block, where a lower bound is pessimistic: there inflation grows
 * the nominal value of held money, here it inflates the goal's cost.
 * <p>
 * When the currency has no usable inflation estimate (EUR and USD have no
 * offline fallback), the whole projection is {@code null} instead of being
 * silently computed from another economy's data - see
 * {@link com.dnu.sfm.dto.GoalProgressDto}.
 *
 * @param scenarioName                          human-readable scenario label
 *                                              ("Pessimistic", "Expected" or
 *                                              "Optimistic")
 * @param annualInflationPercent                annual inflation rate of the
 *                                              scenario as a percentage
 *                                              (e.g. 12.85 for +12.85% p.a.)
 * @param futureNominalTarget                   the goal's cost on the target
 *                                              date in that scenario's money:
 *                                              {@code PV_target x (1+r)^n};
 *                                              this is what the goal will
 *                                              actually cost by then
 * @param projectedPurchasingPowerOfCurrentSavings what the <b>current</b>
 *                                              savings (valued today, held
 *                                              without growth) will buy on
 *                                              the target date, discounted
 *                                              back into today's money:
 *                                              {@code PV_saved / (1+r)^n};
 *                                              {@code null} when the linked
 *                                              accounts could not be valued
 * @param purchasingPowerErosionPercent         share of purchasing power any
 *                                              nominal amount loses when held
 *                                              (without growth) until the
 *                                              target date:
 *                                              {@code (1 - 1/(1+r)^n) x 100};
 *                                              independent of the current
 *                                              savings, {@code 0.00} once the
 *                                              target date has arrived
 * @param finalYearMonthlyNominalContribution   the required monthly saving of
 *                                              the <b>final year</b> expressed
 *                                              in that year's (nominal) money:
 *                                              {@code requiredMonthlySavingsToday x (1+r)^max(0, n-1)}
 *                                              - the plan assumes a real
 *                                              (inflation-indexed) monthly
 *                                              contribution that starts at
 *                                              {@code gap / (12 x n)} in
 *                                              today's prices and grows with
 *                                              inflation every year; the last
 *                                              full year of the horizon
 *                                              therefore pays
 *                                              {@code C_0 x (1+r)^(n-1)},
 *                                              which is exactly the payment
 *                                              due during the final 12 months
 *                                              (not the post-horizon endpoint
 *                                              value {@code C_0 x (1+r)^n});
 *                                              {@code null} when the required
 *                                              monthly amount is unknown
 */
public record ScenarioProjectionDto(
        String scenarioName,
        double annualInflationPercent,
        BigDecimal futureNominalTarget,
        BigDecimal projectedPurchasingPowerOfCurrentSavings,
        BigDecimal purchasingPowerErosionPercent,
        BigDecimal finalYearMonthlyNominalContribution) {
}
