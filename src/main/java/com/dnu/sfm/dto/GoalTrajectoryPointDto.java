package com.dnu.sfm.dto;

import java.math.BigDecimal;

/**
 * One point of the multi-year trajectory of a financial goal - the
 * data behind the progress chart. Points are emitted for every whole year
 * {@code t = 0 .. floor(n)} of the remaining horizon
 * ({@code n = days(today, targetDate) / 365}, Actual/365); when the horizon
 * is fractional, one final point is appended at the exact horizon end
 * {@code yearOffset = n}, carrying the target date's calendar year - the
 * trajectory therefore never overshoots the target date and its terminal
 * values match the scenario projections' horizon figures
 * ({@code ScenarioProjectionDto#futureNominalTarget}).
 * <p>
 * Three series are tracked per point:
 * <ul>
 *   <li>{@code realTargetToday} - the goal in <b>today's money</b>, constant
 *       over time (the inflation-adjusted nominal target is the nominal
 *       series below);</li>
 *   <li>{@code nominalTarget*} - what the goal costs in year {@code t} under
 *       the scenario: {@code PV_target x (1+r)^t};</li>
 *   <li>{@code erodedCurrentSavings*} - the purchasing power in year {@code t}
 *       of the savings accumulated <b>so far</b>, held without further
 *       growth: {@code PV_saved / (1+r)^t} - money kept uninvested loses
 *       purchasing power at the scenario's inflation rate.</li>
 * </ul>
 * <p>
 * Scenario-dependent fields are {@code null} when the goal currency has no
 * usable inflation estimate (the real target line remains chartable in that
 * case) and the eroded-savings fields are additionally {@code null} when the
 * linked accounts could not be valued. The real target is always present.
 *
 * @param yearOffset                        years from today; whole numbers
 *                                          for the yearly points
 *                                          (0 = today, 1 = in one year, ...)
 *                                          and the exact fractional horizon
 *                                          length (e.g. 1.1) for the
 *                                          terminal target-date point
 * @param calendarYear                      the calendar year the offset lands
 *                                          in (e.g. 2027); the terminal
 *                                          point uses the target date's
 *                                          calendar year
 * @param realTargetToday                   the goal's cost in today's money,
 *                                          identical on every point
 * @param nominalTargetExpected             nominal goal cost at this point
 *                                          under the Expected scenario, or
 *                                          {@code null} without an estimate
 * @param nominalTargetPessimistic          same under the Pessimistic
 *                                          scenario (upper inflation bound),
 *                                          or {@code null} without an
 *                                          estimate
 * @param nominalTargetOptimistic           same under the Optimistic scenario
 *                                          (lower inflation bound), or
 *                                          {@code null} without an estimate
 * @param erodedCurrentSavingsExpected      purchasing power of the current
 *                                          savings at this point under the
 *                                          Expected scenario, or {@code null}
 *                                          without an estimate / valuation
 * @param erodedCurrentSavingsPessimistic   same under the Pessimistic
 *                                          scenario, or {@code null}
 * @param erodedCurrentSavingsOptimistic    same under the Optimistic
 *                                          scenario, or {@code null}
 */
public record GoalTrajectoryPointDto(
        double yearOffset,
        int calendarYear,
        BigDecimal realTargetToday,
        BigDecimal nominalTargetExpected,
        BigDecimal nominalTargetPessimistic,
        BigDecimal nominalTargetOptimistic,
        BigDecimal erodedCurrentSavingsExpected,
        BigDecimal erodedCurrentSavingsPessimistic,
        BigDecimal erodedCurrentSavingsOptimistic) {
}
