package com.dnu.sfm.dto;

import com.dnu.sfm.model.Currency;
import com.dnu.sfm.model.FinancialGoal;
import com.dnu.sfm.model.GoalStatus;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * The full progress snapshot of one {@link FinancialGoal}: metadata, the
 * real-money summary in the goal's currency, the per-account valuation of the
 * linked allocations, the inflation scenario projections and the multi-year
 * trajectory. Produced by {@code FinancialGoalService#getGoalProgress} and
 * consumed by the goals detail view and the progress chart (Stage 3).
 * <p>
 * <b>Rounding convention.</b> All monetary/percentage fields are rounded to
 * 2 decimals (HALF_UP) for display; intermediate conversions use a scale of
 * 10 (HALF_EVEN) exactly like {@code PortfolioValuationServiceImpl}.
 * <p>
 * <b>Nullability contract.</b> Nothing is ever shown partially and no other
 * currency's data is ever substituted:
 * <ul>
 *   <li>{@code currentSavedToday} and everything derived from it (gap,
 *       completion, required savings, scenario purchasing-power fields,
 *       trajectory erosion) are {@code null} when any linked account cannot
 *       be valued (missing NBU exchange rate or metal price);</li>
 *   <li>{@code inflationEstimate} and the three scenario projections are
 *       {@code null} when the goal currency has no usable inflation estimate
 *       (EUR/USD have no offline fallback); {@code inflationAvailable} makes
 *       the check explicit for the view;</li>
 *   <li>the {@link #trajectory} list itself is always present - its
 *       scenario-dependent fields follow the same nullability rules, so the
 *       inflation-independent real target line remains chartable;</li>
 *   <li>{@code requiredAnnualSavingsToday} is {@code null} when no time
 *       remains (target date today or past) - nothing can be saved "per
 *       year" over a zero horizon.</li>
 * </ul>
 * <p>
 * <b>Baseline re-anchoring.</b> {@code targetAmountToday} (and every figure
 * derived from it) is expressed in <b>today's</b> purchasing power: the
 * stored {@code FinancialGoal#getTargetAmountToday()} is anchored at
 * {@link #baselineDate} and is compounded by the Expected scenario's
 * inflation rate over {@code days(baselineDate, today)} before it is used.
 * Without an inflation estimate the stored amount is shown as-is (no
 * adjustment is possible), which {@code inflationAvailable = false} makes
 * visible to the view.
 *
 * @param id                          primary key of the goal
 * @param name                        short goal name
 * @param description                 optional description ({@code null} when
 *                                    none)
 * @param currency                    purchasing-power currency; every monetary
 *                                    figure below is expressed in it
 * @param createdAt                   date the goal was created (historical
 *                                    record; the purchasing-power anchor is
 *                                    {@link #baselineDate})
 * @param baselineDate                baseline date (t = 0) the stored target
 *                                    amount's purchasing power is anchored
 *                                    to (set at creation, refreshed when an
 *                                    edit changes the target amount)
 * @param targetDate                  deadline of the goal
 * @param status                      lifecycle state
 * @param remainingYears              remaining horizon in years:
 *                                    {@code max(0, days(today, targetDate)) / 365}
 *                                    (Actual/365); {@code 0} once the target
 *                                    date has arrived
 * @param targetAmountToday           the goal's cost in <b>today's</b> money
 *                                    (PV_target) - the stored baseline amount
 *                                    re-anchored to today with the Expected
 *                                    scenario's inflation over
 *                                    {@code days(baselineDate, today)}; shown
 *                                    unadjusted without an estimate;
 *                                    2 decimals
 * @param currentSavedToday           value of the linked allocations in
 *                                    today's money (PV_saved), 2 decimals;
 *                                    {@code null} when an account cannot be
 *                                    valued; {@code 0.00} for a goal without
 *                                    allocations
 * @param remainingGapToday           {@code max(0, PV_target - PV_saved)} in
 *                                    today's money, 2 decimals; {@code null}
 *                                    when the savings cannot be valued
 * @param completionPercent           {@code PV_saved / PV_target x 100} (can
 *                                    exceed 100 on overfunded goals);
 *                                    {@code null} when the savings cannot be
 *                                    valued
 * @param requiredMonthlySavingsToday constant monthly saving in today's money
 *                                    that closes the gap over the remaining
 *                                    horizon: {@code gap / (n x 12)} (the
 *                                    whole gap when the horizon is shorter
 *                                    than one month); {@code null} when the
 *                                    savings cannot be valued
 * @param requiredAnnualSavingsToday  {@code gap / n} in today's money (the
 *                                    whole gap when the horizon is shorter
 *                                    than one year); {@code null} when the
 *                                    savings cannot be valued or no time
 *                                    remains
 * @param allocations                 per-account valuation rows, ordered like
 *                                    the goal's stored allocations
 * @param inflationAvailable          whether a bootstrap inflation estimate
 *                                    exists for the goal currency
 * @param inflationEstimate           the raw bootstrap estimate, or
 *                                    {@code null} when unavailable
 * @param pessimistic                 projection at the upper inflation bound,
 *                                    or {@code null} when unavailable
 * @param expected                    projection at the sample mean, or
 *                                    {@code null} when unavailable
 * @param optimistic                  projection at the lower inflation bound,
 *                                    or {@code null} when unavailable
 * @param trajectory                  one point per whole year of the horizon
 *                                    ({@code t = 0 .. floor(n)}) plus the
 *                                    exact horizon end when fractional;
 *                                    never {@code null}
 */
public record GoalProgressDto(
        Long id,
        String name,
        String description,
        Currency currency,
        LocalDate createdAt,
        LocalDate baselineDate,
        LocalDate targetDate,
        GoalStatus status,
        double remainingYears,
        BigDecimal targetAmountToday,
        BigDecimal currentSavedToday,
        BigDecimal remainingGapToday,
        BigDecimal completionPercent,
        BigDecimal requiredMonthlySavingsToday,
        BigDecimal requiredAnnualSavingsToday,
        List<GoalAllocationDetailDto> allocations,
        boolean inflationAvailable,
        InflationEstimateDto inflationEstimate,
        ScenarioProjectionDto pessimistic,
        ScenarioProjectionDto expected,
        ScenarioProjectionDto optimistic,
        List<GoalTrajectoryPointDto> trajectory) {
}
