package com.dnu.sfm.service.impl;

import com.dnu.sfm.dto.FinancialGoalFormDto;
import com.dnu.sfm.dto.GoalAllocationDetailDto;
import com.dnu.sfm.dto.GoalProgressDto;
import com.dnu.sfm.dto.GoalTrajectoryPointDto;
import com.dnu.sfm.dto.InflationEstimateDto;
import com.dnu.sfm.dto.ScenarioProjectionDto;
import com.dnu.sfm.exception.GoalNotFoundException;
import com.dnu.sfm.model.*;
import com.dnu.sfm.repository.FinancialGoalRepository;
import com.dnu.sfm.repository.GoalAccountAllocationRepository;
import com.dnu.sfm.service.AccountService;
import com.dnu.sfm.service.ExchangeRateProviderService;
import com.dnu.sfm.service.FinancialGoalService;
import com.dnu.sfm.service.InflationEstimateService;
import com.dnu.sfm.service.NbuMetalPriceService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Orchestrating implementation of {@link FinancialGoalService}: CRUD writes
 * are delegated to the transactional {@link FinancialGoalStore} bean (so the
 * transactional semantics stay intact - no Spring self-invocation), and the
 * progress projection runs <b>outside</b> any database transaction on top of
 * fetch-join repository reads, keeping no SQLite connection busy while the
 * inflation estimate or the NBU rates are being resolved.
 * <p>
 * <b>The financial model.</b> A goal is stated in the purchasing power of its
 * baseline date (t = 0, {@code FinancialGoal#getEffectiveBaselineDate()}):
 * the user states what it costs <b>today</b> at creation/edit time and the
 * stored {@code targetAmountToday} is anchored there. The projection first
 * re-anchors the stored amount into <b>today's</b> purchasing power -
 * {@code PV_target = targetAmountToday x (1+r_exp)^e} with
 * {@code e = max(0, days(baseline, today)) / 365} (Actual/365) and the
 * Expected scenario rate {@code r_exp} as the best estimate of the
 * <b>elapsed</b> (historical) inflation - so progress tracking compares
 * like with like. Without an inflation estimate the stored amount is used
 * unadjusted. With {@code n = max(0, days(today, targetDate)) / 365} and a
 * scenario's annual inflation rate r:
 * <ul>
 *   <li>nominal target on the deadline: {@code FV_target = PV_target x (1+r)^n}
 *       (the elapsed baseline inflation is shared by all scenarios as history;
 *       the scenarios differ about the future)</li>
 *   <li>current savings in today's money: {@code PV_saved = sum(account
 *       value in goal currency x allocation percent)}</li>
 *   <li>purchasing power of those savings on the deadline (held without
 *       growth): {@code PV_saved / (1+r)^n}</li>
 *   <li>remaining gap in today's money: {@code max(0, PV_target - PV_saved)}</li>
 *   <li>required saving in today's money (real-indexed contributions starting
 *       at {@code C_0} and growing with inflation each year):
 *       {@code C_annual = gap / n} for {@code n >= 1} (the whole gap below a
 *       year), {@code C_monthly = gap / (12 x n)} for {@code 12 x n >= 1}
 *       (the whole gap below a month); nominal final-year monthly =
 *       {@code C_monthly x (1+r)^max(0, n-1)} - the payment actually due
 *       during the last 12 months, not the post-horizon endpoint value</li>
 *   <li>trajectory per whole year {@code t = 0 .. floor(n)}:
 *       {@code FV_target(t) = PV_target x (1+r)^t}, real target constant,
 *       {@code PV_saved(t) = PV_saved / (1+r)^t}; when the horizon is
 *       fractional, one final point at the exact {@code t = n} (the target
 *       date) is appended, so the chart never overshoots the deadline and
 *       its terminal values match the scenario projections</li>
 * </ul>
 * <p>
 * The three scenarios map the bootstrap estimate by inflation severity:
 * <b>Pessimistic</b> = upper bound (the target costs the most), <b>Expected</b>
 * = sample mean, <b>Optimistic</b> = lower bound - the inverse of the
 * home-page savings block, where a low bound is bad for held money.
 * <p>
 * <b>Valuation conventions</b> (identical to {@code PortfolioValuationServiceImpl}):
 * cash and deposit accounts count their principal only
 * ({@code Account.balance}) - deposit interest is deliberately never counted,
 * because it is not guaranteed until the maturity close settles
 * principal + net interest into a cash account (the settlement interest is
 * computed dynamically by {@code DepositInterestCalculatorService}; the
 * {@code DepositAccount.accruedInterest} column stays zero and is a lifecycle
 * placeholder only), precious metal accounts count their physical weight at
 * the latest stored NBU accounting price per gram (GOLD &rarr; XAU, SILVER
 * &rarr; XAG), everything is cross-converted through UAH with an intermediate
 * scale of 10 (HALF_EVEN) and displayed with 2 decimals (HALF_UP). Missing
 * rates/prices leave the affected fields {@code null} - never a misleading
 * partial total.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class FinancialGoalServiceImpl implements FinancialGoalService {

    /** The allocation-total threshold the overbooking checks compare against. */
    private static final BigDecimal HUNDRED = new BigDecimal("100");

    /**
     * Scale of intermediate cross-rate conversions and divisions (far above
     * any display precision, so rounding never becomes visible in results) -
     * same convention as {@code PortfolioValuationServiceImpl}.
     */
    private static final int CONVERSION_SCALE = 10;

    /**
     * Precision of the compounding-factor math ({@code (1+r)^t}) -
     * {@link MathContext#DECIMAL64}, matching
     * {@code DepositInterestCalculatorService}.
     */
    private static final MathContext GROWTH_MATH_CONTEXT = MathContext.DECIMAL64;

    /**
     * Tolerance below which a fractional horizon is treated as a whole number
     * of years (guards the trajectory against double-representation noise on
     * Actual/365 quotients that are mathematically exact).
     */
    private static final double YEARS_EPSILON = 1e-9;

    /** Scale of the final user-facing amounts and percentages. */
    private static final int DISPLAY_SCALE = 2;

    /** Storage scale of the allocation percentage columns (100.0000). */
    private static final int PERCENT_SCALE = 4;

    private final FinancialGoalStore goalStore;
    private final FinancialGoalRepository goalRepository;
    private final GoalAccountAllocationRepository allocationRepository;
    private final AccountService accountService;
    private final InflationEstimateService inflationEstimateService;
    private final ExchangeRateProviderService exchangeRateProviderService;
    private final NbuMetalPriceService nbuMetalPriceService;

    // ------------------------------------------------------------------
    // CRUD orchestration: transactional store first, projection after the
    // update has committed - the projection's remote lookups must not run
    // inside a write transaction.
    // ------------------------------------------------------------------

    @Override
    public GoalProgressDto createGoal(FinancialGoalFormDto form) {
        FinancialGoal saved = goalStore.createGoal(form);
        return getGoalProgress(saved.getId());
    }

    @Override
    public GoalProgressDto updateGoal(Long id, FinancialGoalFormDto form) {
        goalStore.updateGoal(id, form);
        return getGoalProgress(id);
    }

    @Override
    public void deleteGoal(Long id) {
        goalStore.deleteGoal(id);
    }

    // ------------------------------------------------------------------
    // Progress projection
    // ------------------------------------------------------------------

    @Override
    public GoalProgressDto getGoalProgress(Long id) {
        FinancialGoal goal = goalRepository.findByIdWithAllocations(id)
                .orElseThrow(() -> new GoalNotFoundException(id));
        return projectGoal(goal);
    }

    @Override
    public List<GoalProgressDto> getAllGoalProgress() {
        List<FinancialGoal> goals = goalRepository.findAllWithAllocations();
        // The valuation context (one rate sheet + one price sheet) is shared
        // by every goal; it is only worth loading when at least one goal has
        // allocations to value.
        boolean needsValuation = goals.stream().anyMatch(goal -> !goal.getAllocations().isEmpty());
        ValuationContext context = needsValuation ? loadValuationContext() : ValuationContext.empty();

        List<GoalProgressDto> progress = new ArrayList<>(goals.size());
        for (FinancialGoal goal : goals) {
            progress.add(projectGoal(goal, context));
        }
        return progress;
    }

    @Override
    @Transactional(readOnly = true)
    public BigDecimal getRemainingAllocatablePercent(Long accountId, Long excludeGoalId) {
        // Existence check first: unknown accounts fail loudly instead of
        // reporting a bogus 100.0000% of nothing.
        accountService.getAccountById(accountId);

        BigDecimal allocated = BigDecimal.ZERO;
        for (GoalAccountAllocation allocation : allocationRepository.findByAccountId(accountId)) {
            if (allocation.getAllocationPercent() == null) {
                continue;
            }
            if (excludeGoalId != null
                    && allocation.getGoal() != null
                    && excludeGoalId.equals(allocation.getGoal().getId())) {
                continue;
            }
            allocated = allocated.add(allocation.getAllocationPercent());
        }
        return HUNDRED.subtract(allocated).setScale(PERCENT_SCALE, RoundingMode.HALF_UP);
    }

    // ------------------------------------------------------------------
    // Internals
    // ------------------------------------------------------------------

    private GoalProgressDto projectGoal(FinancialGoal goal) {
        ValuationContext context = goal.getAllocations().isEmpty()
                ? ValuationContext.empty()
                : loadValuationContext();
        return projectGoal(goal, context);
    }

    /**
     * Builds the full progress snapshot of one goal from an already-loaded
     * (fetch-joined, detached) entity and the shared valuation context.
     */
    private GoalProgressDto projectGoal(FinancialGoal goal, ValuationContext context) {
        LocalDate today = LocalDate.now();
        double years = remainingYears(goal, today);

        // --- valuation of the linked accounts in the goal's currency ---
        boolean valuationComplete = true;
        BigDecimal savedRaw = BigDecimal.ZERO;
        List<GoalAllocationDetailDto> allocationRows = new ArrayList<>();
//        for (GoalAccountAllocation allocation : goal.getAllocations()) {
//            Account account = allocation.getAccount();
//            BigDecimal valueInUah = accountValueInUah(account, context);
//            BigDecimal goalRate = goalCurrencyRate(goal.getCurrency(), context);
//            BigDecimal rawInGoalCcy = null;
//            BigDecimal allocatedInGoalCcy = null;
//            if (valueInUah == null || goalRate == null) {
//                // All-or-nothing: one invaluable account hides every total
//                // instead of producing a misleading partial sum.
//                valuationComplete = false;
//            } else {
//                rawInGoalCcy = valueInUah.divide(goalRate, CONVERSION_SCALE, RoundingMode.HALF_EVEN);
//                allocatedInGoalCcy = rawInGoalCcy
//                        .multiply(allocation.getAllocationPercent())
//                        .divide(HUNDRED, CONVERSION_SCALE, RoundingMode.HALF_EVEN);
//                savedRaw = savedRaw.add(allocatedInGoalCcy);
//            }
//            allocationRows.add(new GoalAllocationDetailDto(
//                    account.getId(),
//                    account.getName(),
//                    accountTypeLabel(account),
//                    account.getCurrency(),
//                    account.getStatus(),
//                    allocation.getAllocationPercent(),
//                    display(rawInGoalCcy),
//                    display(allocatedInGoalCcy)));
//        }
        for (GoalAccountAllocation allocation : goal.getAllocations()) {
            Account account = allocation.getAccount();
            boolean isActive = account.getStatus() == AccountStatus.ACTIVE;

            BigDecimal valueInUah = isActive ? accountValueInUah(account, context) : BigDecimal.ZERO;
            BigDecimal goalRate = goalCurrencyRate(goal.getCurrency(), context);
            BigDecimal rawInGoalCcy = null;
            BigDecimal allocatedInGoalCcy = null;

            if (valueInUah == null || goalRate == null) {
                // All-or-nothing: one unvaluable ACTIVE account hides every total
                // instead of producing a misleading partial sum.
                valuationComplete = false;
            } else if (!isActive) {
                // Keep allocation row visible for the inactive account warning,
                // without counting inaccessible funds toward goal progress.
                rawInGoalCcy = BigDecimal.ZERO;
                allocatedInGoalCcy = BigDecimal.ZERO;
            } else {
                rawInGoalCcy = valueInUah.divide(goalRate, CONVERSION_SCALE, RoundingMode.HALF_EVEN);
                allocatedInGoalCcy = rawInGoalCcy
                        .multiply(allocation.getAllocationPercent())
                        .divide(HUNDRED, CONVERSION_SCALE, RoundingMode.HALF_EVEN);
                savedRaw = savedRaw.add(allocatedInGoalCcy);
            }

            allocationRows.add(new GoalAllocationDetailDto(
                    account.getId(),
                    account.getName(),
                    accountTypeLabel(account),
                    account.getCurrency(),
                    account.getStatus(),
                    allocation.getAllocationPercent(),
                    display(rawInGoalCcy),
                    display(allocatedInGoalCcy)));
        }
        BigDecimal savedRawUsable = valuationComplete ? savedRaw : null;
        BigDecimal savedToday = display(savedRawUsable);

        // --- inflation estimate (loaded first: it re-anchors the target) ---
        InflationEstimateDto estimate = loadInflationEstimate(goal.getCurrency());
        boolean inflationAvailable = estimate != null;
        Double pessimisticRate = inflationAvailable ? estimate.upperBoundPercent() : null;
        Double expectedRate = inflationAvailable ? estimate.sampleMeanPercent() : null;
        Double optimisticRate = inflationAvailable ? estimate.lowerBoundPercent() : null;

        // --- real-money summary (today's money, scenario-independent) ---
        // The stored target amount is anchored at the goal's baseline date;
        // re-anchor it into today's purchasing power with the Expected rate
        // (the best estimate of the inflation that has already elapsed), so
        // gap/completion compare like with like. Without an estimate the
        // stored amount is used as-is - the view explains the missing
        // adjustment through inflationAvailable = false.
        BigDecimal targetRaw = goal.getTargetAmountToday();
        double baselineYears = baselineElapsedYears(goal, today);
        BigDecimal baselineGrowth = inflationAvailable
                ? growthFactor(expectedRate, baselineYears)
                : null;
        BigDecimal targetTodayRaw = baselineGrowth != null
                ? targetRaw.multiply(baselineGrowth)
                : targetRaw;
        BigDecimal gapRaw = savedRawUsable == null
                ? null
                : targetTodayRaw.subtract(savedRawUsable).max(BigDecimal.ZERO);
        BigDecimal completionPercent = savedRawUsable == null
                ? null
                : display(savedRawUsable.multiply(HUNDRED).divide(targetTodayRaw, CONVERSION_SCALE, RoundingMode.HALF_EVEN));
        BigDecimal monthlyRaw = requiredMonthlyRaw(gapRaw, years);
        BigDecimal annualRaw = requiredAnnualRaw(gapRaw, years);

        // --- inflation scenario projections (compound from today on) ---
        ScenarioProjectionDto pessimistic = inflationAvailable
                ? scenarioProjection("Pessimistic", pessimisticRate, targetTodayRaw, savedRawUsable, years, monthlyRaw)
                : null;
        ScenarioProjectionDto expected = inflationAvailable
                ? scenarioProjection("Expected", expectedRate, targetTodayRaw, savedRawUsable, years, monthlyRaw)
                : null;
        ScenarioProjectionDto optimistic = inflationAvailable
                ? scenarioProjection("Optimistic", optimisticRate, targetTodayRaw, savedRawUsable, years, monthlyRaw)
                : null;

        List<GoalTrajectoryPointDto> trajectory = buildTrajectory(today, goal.getTargetDate(), years,
                targetTodayRaw, savedRawUsable, pessimisticRate, expectedRate, optimisticRate);

        return new GoalProgressDto(
                goal.getId(),
                goal.getName(),
                goal.getDescription(),
                goal.getCurrency(),
                goal.getCreatedAt(),
                goal.getEffectiveBaselineDate(),
                goal.getTargetDate(),
                goal.getStatus(),
                years,
                display(targetTodayRaw),
                savedToday,
                display(gapRaw),
                completionPercent,
                display(monthlyRaw),
                display(annualRaw),
                allocationRows,
                inflationAvailable,
                estimate,
                pessimistic,
                expected,
                optimistic,
                trajectory);
    }

    /**
     * Remaining horizon in years, Actual/365: {@code max(0, days(today,
     * targetDate)) / 365.0}. The projection baseline is today (not the
     * goal's baseline date - elapsed inflation is handled by re-anchoring
     * the target, see {@link #baselineElapsedYears}), and a reached/past
     * deadline yields {@code 0} - no further compounding or discounting.
     */
    private static double remainingYears(FinancialGoal goal, LocalDate today) {
        long days = ChronoUnit.DAYS.between(today, goal.getTargetDate());
        if (days <= 0) {
            return 0.0;
        }
        return days / 365.0;
    }

    /**
     * Elapsed time between the goal's purchasing-power baseline (t = 0) and
     * today, Actual/365: {@code max(0, days(baseline, today)) / 365.0}.
     * Compounding the stored target amount by this period (with the Expected
     * scenario rate as the best estimate of already-elapsed inflation)
     * re-anchors it into today's purchasing power; a baseline of today (or a
     * legacy row without one) yields {@code 0} - no adjustment.
     */
    private static double baselineElapsedYears(FinancialGoal goal, LocalDate today) {
        LocalDate baseline = goal.getEffectiveBaselineDate();
        if (baseline == null) {
            return 0.0;
        }
        long days = ChronoUnit.DAYS.between(baseline, today);
        if (days <= 0) {
            return 0.0;
        }
        return days / 365.0;
    }

    /**
     * The required monthly saving in today's money (start of the
     * real-indexed contribution plan): {@code gap / (n x 12)}; when the
     * horizon is shorter than one month the whole gap is due within the
     * first month. {@code null} when the gap is unknown.
     */
    private static BigDecimal requiredMonthlyRaw(BigDecimal gapRaw, double years) {
        if (gapRaw == null) {
            return null;
        }
        double months = years * 12.0;
        return months >= 1.0
                ? gapRaw.divide(BigDecimal.valueOf(months), CONVERSION_SCALE, RoundingMode.HALF_EVEN)
                : gapRaw;
    }

    /**
     * The required annual saving in today's money: {@code gap / n}; when the
     * horizon is shorter than one year the whole gap is due within the
     * horizon itself - dividing by a fractional year would display an
     * annualized figure larger than the entire remaining gap.
     * {@code null} when the gap is unknown or no time remains.
     */
    private static BigDecimal requiredAnnualRaw(BigDecimal gapRaw, double years) {
        if (gapRaw == null || years <= 0.0) {
            return null;
        }
        return years >= 1.0
                ? gapRaw.divide(BigDecimal.valueOf(years), CONVERSION_SCALE, RoundingMode.HALF_EVEN)
                : gapRaw;
    }

    /**
     * One scenario projection: nominal target, purchasing power of the
     * current savings and purchasing-power erosion over the horizon, plus
     * the nominal monthly contribution of the final year.
     *
     * @param targetTodayRaw the goal's cost in <b>today's</b> money (already
     *                       re-anchored from the goal's baseline date)
     * @param monthlyRaw     required monthly saving in today's money (the
     *                       {@code C_0} start of the real-indexed plan)
     */
    private ScenarioProjectionDto scenarioProjection(String scenarioName, double annualRatePercent,
            BigDecimal targetTodayRaw, BigDecimal savedRaw, double years, BigDecimal monthlyRaw) {
        BigDecimal growth = growthFactor(annualRatePercent, years);
        BigDecimal futureNominal = growth == null ? null : display(targetTodayRaw.multiply(growth));
        BigDecimal projectedPurchasingPower = growth == null || savedRaw == null
                ? null
                : display(savedRaw.divide(growth, CONVERSION_SCALE, RoundingMode.HALF_EVEN));
        // Any nominal amount loses (1 - 1/(1+r)^n) of its purchasing power -
        // independent of how much is actually held.
        BigDecimal erosion = growth == null
                ? null
                : display(BigDecimal.ONE
                        .subtract(BigDecimal.ONE.divide(growth, CONVERSION_SCALE, RoundingMode.HALF_EVEN))
                        .multiply(HUNDRED));
        // The plan's monthly contribution is real-indexed: it starts at C_0
        // (today's money) and grows with inflation each year. The final year
        // of the horizon therefore pays C_0 x (1+r)^(n-1) - the payment due
        // during the last 12 months - not the post-horizon endpoint value
        // C_0 x (1+r)^n, which would belong to year n+1.
        BigDecimal finalYearGrowth = growth == null
                ? null
                : growthFactor(annualRatePercent, Math.max(0.0, years - 1.0));
        BigDecimal finalYearMonthly = finalYearGrowth == null || monthlyRaw == null
                ? null
                : display(monthlyRaw.multiply(finalYearGrowth));
        return new ScenarioProjectionDto(
                scenarioName,
                annualRatePercent,
                futureNominal,
                projectedPurchasingPower,
                erosion,
                finalYearMonthly);
    }

    /**
     * The compounding factor {@code (1+r)^n} as a fixed-point value,
     * computed deterministically in {@code BigDecimal} (never via a full
     * {@code double} conversion of the operands): the base
     * {@code 1 + r/100} stays a {@code BigDecimal}, a whole-number exponent
     * uses {@link BigDecimal#pow(int, MathContext)} with
     * {@link MathContext#DECIMAL64} (matching
     * {@code DepositInterestCalculatorService}) and only a fractional
     * remainder {@code f = n - floor(n)} falls back to
     * {@code Math.pow(base, f)} on the base's double value. {@code null}
     * when the factor is degenerate (defends the downstream divisions
     * against the practically impossible case of an unusable rate, e.g. a
     * rate of -100% or below).
     */
    private BigDecimal growthFactor(double annualRatePercent, double years) {
        if (!Double.isFinite(annualRatePercent) || !Double.isFinite(years)) {
            log.warn("Degenerate growth factor input (rate={}, years={}) - scenario figures not available",
                    annualRatePercent, years);
            return null;
        }
        BigDecimal base = BigDecimal.ONE.add(
                BigDecimal.valueOf(annualRatePercent).divide(HUNDRED, CONVERSION_SCALE, RoundingMode.HALF_EVEN));
        if (base.signum() <= 0) {
            log.warn("Degenerate growth base {} for rate {} over {} years - scenario figures not available",
                    base, annualRatePercent, years);
            return null;
        }
        try {
            BigDecimal factor;
            int wholeYears = (int) Math.floor(years);
            if (years <= 0.0) {
                // Defensive: exponents below zero are not reachable today
                // (remaining years and trajectory offsets are clamped at 0),
                // so fall back to the double path instead of a negative pow.
                factor = BigDecimal.valueOf(Math.pow(base.doubleValue(), years));
            } else {
                factor = base.pow(wholeYears, GROWTH_MATH_CONTEXT);
                double fraction = years - wholeYears;
                if (fraction > 0.0) {
                    factor = factor.multiply(BigDecimal.valueOf(Math.pow(base.doubleValue(), fraction)));
                }
            }
            if (factor.signum() <= 0 || !Double.isFinite(factor.doubleValue())) {
                log.warn("Degenerate growth factor {} for rate {} over {} years - scenario figures not available",
                        factor, annualRatePercent, years);
                return null;
            }
            return factor.setScale(CONVERSION_SCALE, RoundingMode.HALF_EVEN);
        } catch (ArithmeticException | NumberFormatException ex) {
            log.warn("Could not compute growth factor for rate {} over {} years: {} - scenario figures not available",
                    annualRatePercent, years, ex.getMessage());
            return null;
        }
    }

    /**
     * One trajectory point per whole year {@code t = 0 .. floor(n)}, plus a
     * final point at the exact horizon {@code t = n} (the target date, with
     * its calendar year) when the horizon is fractional - so the terminal
     * values match the scenario projections and never overshoot the
     * deadline. The real target is always filled; scenario fields are
     * {@code null} without an inflation estimate and the eroded-savings
     * series additionally without a valuation.
     */
    private List<GoalTrajectoryPointDto> buildTrajectory(LocalDate today, LocalDate targetDate, double years,
            BigDecimal targetTodayRaw, BigDecimal savedRaw,
            Double pessimisticRate, Double expectedRate, Double optimisticRate) {
        int lastWholeYear = (int) Math.floor(years);
        boolean hasTerminalPoint = years - lastWholeYear > YEARS_EPSILON;
        List<GoalTrajectoryPointDto> points = new ArrayList<>(lastWholeYear + 2);
        for (int t = 0; t <= lastWholeYear; t++) {
            points.add(trajectoryPoint(t, today.plusYears(t).getYear(), targetTodayRaw, savedRaw,
                    pessimisticRate, expectedRate, optimisticRate));
        }
        if (hasTerminalPoint) {
            // The exact horizon end lands on the target date - use its
            // calendar year and the exact fractional exponent so the
            // terminal values equal the scenario projections' horizon row.
            points.add(trajectoryPoint(years, targetDate.getYear(), targetTodayRaw, savedRaw,
                    pessimisticRate, expectedRate, optimisticRate));
        }
        return points;
    }

    /** One trajectory point at the given (whole or fractional) year offset. */
    private GoalTrajectoryPointDto trajectoryPoint(double yearOffset, int calendarYear,
            BigDecimal targetTodayRaw, BigDecimal savedRaw,
            Double pessimisticRate, Double expectedRate, Double optimisticRate) {
        return new GoalTrajectoryPointDto(
                yearOffset,
                calendarYear,
                display(targetTodayRaw),
                nominalTarget(targetTodayRaw, expectedRate, yearOffset),
                nominalTarget(targetTodayRaw, pessimisticRate, yearOffset),
                nominalTarget(targetTodayRaw, optimisticRate, yearOffset),
                erodedSavings(savedRaw, expectedRate, yearOffset),
                erodedSavings(savedRaw, pessimisticRate, yearOffset),
                erodedSavings(savedRaw, optimisticRate, yearOffset));
    }

    /** {@code PV_target x (1+r)^t} for one trajectory point. */
    private BigDecimal nominalTarget(BigDecimal targetTodayRaw, Double annualRatePercent, double yearOffset) {
        if (annualRatePercent == null) {
            return null;
        }
        BigDecimal growth = growthFactor(annualRatePercent, yearOffset);
        return growth == null ? null : display(targetTodayRaw.multiply(growth));
    }

    /** {@code PV_saved / (1+r)^t} for one trajectory point. */
    private BigDecimal erodedSavings(BigDecimal savedRaw, Double annualRatePercent, double yearOffset) {
        if (savedRaw == null || annualRatePercent == null) {
            return null;
        }
        BigDecimal growth = growthFactor(annualRatePercent, yearOffset);
        return growth == null
                ? null
                : display(savedRaw.divide(growth, CONVERSION_SCALE, RoundingMode.HALF_EVEN));
    }

    // ------------------------------------------------------------------
    // Account valuation (portfolio conventions)
    // ------------------------------------------------------------------

    /**
     * Current value of one allocated account in UAH, or {@code null} when it
     * cannot be valued. Cash/deposit accounts: principal only - deposit
     * interest is deliberately never counted because it is not guaranteed
     * until the maturity close settles the payout into a cash account (it is
     * computed dynamically by {@code DepositInterestCalculatorService}; the
     * {@code DepositAccount.accruedInterest} column stays zero and is never
     * an accumulating figure). Precious metal accounts: physical weight at
     * the latest stored NBU accounting price per gram - the recorded
     * purchase-time balance is deliberately never used.
     */
    private BigDecimal accountValueInUah(Account account, ValuationContext context) {
        if (account == null) {
            return null;
        }
        if (account instanceof PreciousMetalAccount metalAccount) {
            return metalAccountValueInUah(metalAccount, context);
        }
        BigDecimal balance = account.getBalance();
        Currency currency = account.getCurrency();
        if (balance == null || currency == null) {
            return null;
        }
        BigDecimal rate = currency == Currency.UAH
                ? BigDecimal.ONE
                : context.ratesToUah().get(currency.name());
        if (rate == null || rate.signum() <= 0) {
            return null;
        }
        return balance.multiply(rate);
    }

    /**
     * Weight x latest NBU accounting price per gram of the held metal in
     * UAH, or {@code null} when the metal type or its price is missing.
     * Accounts with zero weight simply value to zero.
     */
    private BigDecimal metalAccountValueInUah(PreciousMetalAccount account, ValuationContext context) {
        if (account.getMetalType() == null || account.getTotalWeightGrams() == null) {
            return null;
        }
        NbuMetalPrice price = context.pricesByValCode().get(nbuValCode(account.getMetalType()));
        if (price == null) {
            return null;
        }
        BigDecimal pricePerGram = price.getRatePerGram();
        if (pricePerGram == null || pricePerGram.signum() <= 0) {
            return null;
        }
        return account.getTotalWeightGrams().multiply(pricePerGram);
    }

    /**
     * The NBU banking-metal symbol code a {@link MetalType} is quoted under:
     * XAU for gold, XAG for silver.
     */
    private static String nbuValCode(MetalType metalType) {
        return switch (metalType) {
            case GOLD -> "XAU";
            case SILVER -> "XAG";
        };
    }

    /**
     * UAH per 1 unit of the goal currency (the conversion base every
     * valuation divides by); UAH itself needs no rate, a missing sheet entry
     * yields {@code null} and blocks the valuation.
     */
    private static BigDecimal goalCurrencyRate(Currency goalCurrency, ValuationContext context) {
        if (goalCurrency == null) {
            return null;
        }
        if (goalCurrency == Currency.UAH) {
            return BigDecimal.ONE;
        }
        return context.ratesToUah().get(goalCurrency.name());
    }

    /** Display label of an account kind for the allocation detail rows. */
    private static String accountTypeLabel(Account account) {
        if (account instanceof PreciousMetalAccount metalAccount) {
            if (metalAccount.getMetalType() == MetalType.GOLD) {
                return "Gold";
            }
            if (metalAccount.getMetalType() == MetalType.SILVER) {
                return "Silver";
            }
        }
        if (account instanceof DepositAccount) {
            return "Deposit";
        }
        if (account instanceof CashAccount) {
            return "Cash";
        }
        return account.getClass().getSimpleName();
    }

    // ------------------------------------------------------------------
    // External data (loaded outside any transaction)
    // ------------------------------------------------------------------

    /**
     * The rate sheet (UAH per 1 unit of every currency) and the latest NBU
     * metal prices, resolved once per projection run. A failing provider
     * degrades to an empty sheet - the affected accounts simply cannot be
     * valued and the totals surface as {@code null}.
     */
    private ValuationContext loadValuationContext() {
        Map<String, BigDecimal> ratesToUah = new HashMap<>();
        ratesToUah.put(Currency.UAH.name(), BigDecimal.ONE);
        try {
            ratesToUah.putAll(exchangeRateProviderService.getEffectiveRatesForDate(LocalDate.now()));
            // The provider may carry UAH as a quoted currency; the conversion
            // base always stays exactly 1.
            ratesToUah.put(Currency.UAH.name(), BigDecimal.ONE);
        } catch (Exception ex) {
            log.warn("Could not load NBU exchange rates for goal valuation: {}", ex.getMessage());
        }

        Map<String, NbuMetalPrice> pricesByValCode = new HashMap<>();
        try {
            for (NbuMetalPrice price : nbuMetalPriceService.getLatestPrices()) {
                if (price != null && price.getValCode() != null) {
                    pricesByValCode.putIfAbsent(price.getValCode().trim().toUpperCase(Locale.ROOT), price);
                }
            }
        } catch (Exception ex) {
            log.warn("Could not load NBU metal prices for goal valuation: {}", ex.getMessage());
        }
        return new ValuationContext(ratesToUah, pricesByValCode);
    }

    /**
     * The bootstrap inflation estimate of the goal currency, or {@code null}
     * when none is available (EUR/USD have no offline fallback). A failing
     * lookup degrades to {@code null} as well - the scenarios simply stay
     * hidden instead of being computed from another economy's data.
     */
    private InflationEstimateDto loadInflationEstimate(Currency currency) {
        try {
            return inflationEstimateService.getInflationEstimate(currency);
        } catch (Exception ex) {
            log.warn("Could not load inflation estimate for {}: {}", currency, ex.getMessage());
            return null;
        }
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    /** Rounds a computed value to the display scale; null-safe. */
    private static BigDecimal display(BigDecimal value) {
        return value == null ? null : value.setScale(DISPLAY_SCALE, RoundingMode.HALF_UP);
    }

    /**
     * Shared external data of one projection run: the UAH-based rate sheet
     * keyed by currency name (UAH always maps to 1) and the latest NBU metal
     * price per banking-metal symbol code (XAU/XAG).
     */
    private record ValuationContext(Map<String, BigDecimal> ratesToUah, Map<String, NbuMetalPrice> pricesByValCode) {

        /** A context with UAH-only rates and no metal prices. */
        static ValuationContext empty() {
            return new ValuationContext(Map.of(Currency.UAH.name(), BigDecimal.ONE), Map.of());
        }
    }
}
