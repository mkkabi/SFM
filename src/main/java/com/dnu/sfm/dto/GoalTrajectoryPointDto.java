package com.dnu.sfm.dto;

import java.math.BigDecimal;

/**
 * One yearly point of the multi-year trajectory of a financial goal - the
 * data behind the progress chart. Points are emitted for every whole year
 * {@code t = 0 .. ceil(n)} of the remaining horizon
 * ({@code n = days(today, targetDate) / 365}, Actual/365), so the last point
 * reaches slightly past the target date when the horizon is not a whole
 * number of years.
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
 * @param yearOffset                        whole years from today
 *                                          (0 = today, 1 = in one year, ...)
 * @param calendarYear                      the calendar year the offset lands
 *                                          in (e.g. 2027)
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
        int yearOffset,
        int calendarYear,
        BigDecimal realTargetToday,
        BigDecimal nominalTargetExpected,
        BigDecimal nominalTargetPessimistic,
        BigDecimal nominalTargetOptimistic,
        BigDecimal erodedCurrentSavingsExpected,
        BigDecimal erodedCurrentSavingsPessimistic,
        BigDecimal erodedCurrentSavingsOptimistic) {
}
