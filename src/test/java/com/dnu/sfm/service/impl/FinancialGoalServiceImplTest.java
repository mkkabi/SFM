package com.dnu.sfm.service.impl;

import com.dnu.sfm.dto.FinancialGoalFormDto;
import com.dnu.sfm.dto.GoalAllocationRowDto;
import com.dnu.sfm.dto.GoalProgressDto;
import com.dnu.sfm.dto.GoalTrajectoryPointDto;
import com.dnu.sfm.dto.InflationEstimateDto;
import com.dnu.sfm.exception.AccountNotFoundException;
import com.dnu.sfm.exception.GoalNotFoundException;
import com.dnu.sfm.model.CashAccount;
import com.dnu.sfm.model.Currency;
import com.dnu.sfm.model.DepositAccount;
import com.dnu.sfm.model.FinancialGoal;
import com.dnu.sfm.model.GoldAccount;
import com.dnu.sfm.model.GoalAccountAllocation;
import com.dnu.sfm.model.GoalStatus;
import com.dnu.sfm.model.AccountStatus;
import com.dnu.sfm.model.NbuMetalPrice;
import com.dnu.sfm.model.PreciousMetalAccount;
import com.dnu.sfm.model.SilverAccount;
import com.dnu.sfm.repository.FinancialGoalRepository;
import com.dnu.sfm.repository.GoalAccountAllocationRepository;
import com.dnu.sfm.service.AccountService;
import com.dnu.sfm.service.ExchangeRateProviderService;
import com.dnu.sfm.service.InflationEstimateService;
import com.dnu.sfm.service.NbuMetalPriceService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Verifies the Stage 2 goal service end to end over mocked collaborators:
 * the purchasing-power math across the three inflation scenarios, the
 * portfolio-convention valuation of multi-currency and metal accounts, the
 * gap/required-savings formulas, the graceful degradation paths (missing
 * inflation estimate, missing NBU prices, missing/exploding rate provider)
 * and the write-side validation of the transactional store.
 */
@ExtendWith(MockitoExtension.class)
class FinancialGoalServiceImplTest {

    private static final LocalDate PRICE_DATE = LocalDate.of(2026, 12, 6);

    /** The allocation-total threshold, mirroring the store/service constant. */
    private static final BigDecimal HUNDRED = new BigDecimal("100");

    /** Latest stored NBU prices of the existing holdings tests: 5,404.3052 / 67.0073 UAH per gram. */
    private static final String GOLD_PER_OUNCE = "168092.68";
    private static final String SILVER_PER_OUNCE = "2084.16";

    @Mock
    private FinancialGoalRepository goalRepository;

    @Mock
    private GoalAccountAllocationRepository allocationRepository;

    @Mock
    private AccountService accountService;

    @Mock
    private InflationEstimateService inflationEstimateService;

    @Mock
    private ExchangeRateProviderService exchangeRateProviderService;

    @Mock
    private NbuMetalPriceService nbuMetalPriceService;

    private FinancialGoalStore store;
    private FinancialGoalServiceImpl service;

    @BeforeEach
    void setUp() {
        store = new FinancialGoalStore(goalRepository, allocationRepository, accountService);
        service = new FinancialGoalServiceImpl(store, goalRepository, allocationRepository, accountService,
                inflationEstimateService, exchangeRateProviderService, nbuMetalPriceService);
    }

    // ------------------------------------------------------------------
    // Scenario 1: nominal target projection across the inflation scenarios
    // ------------------------------------------------------------------

    @Test
    @DisplayName("A 20-year goal created a year ago re-anchors its target to today and projects across the scenarios")
    void projectsNominalTargetAcrossScenarios() {
        LocalDate today = LocalDate.now();
        LocalDate baseline = today.minusYears(1);
        LocalDate targetDate = today.plusYears(20);
        FinancialGoal goal = goal("Retirement Fund", "1000000", Currency.UAH, baseline, targetDate);
        when(goalRepository.findByIdWithAllocations(1L)).thenReturn(Optional.of(goal));
        when(inflationEstimateService.getInflationEstimate(Currency.UAH))
                .thenReturn(estimate(10.0, 6.0, 14.0));

        GoalProgressDto dto = service.getGoalProgress(1L);

        double e = ChronoUnit.DAYS.between(baseline, today) / 365.0; // elapsed inflation
        double n = ChronoUnit.DAYS.between(today, targetDate) / 365.0;
        assertThat(dto.inflationAvailable()).isTrue();
        assertThat(dto.remainingYears()).isCloseTo(n, within(1e-9));
        // The baseline is exposed so the view can show the anchor date
        assertThat(dto.baselineDate()).isEqualTo(baseline);

        // Re-anchoring: 1,000,000 stated a year ago compounds by the Expected
        // rate (10% p.a.) over the elapsed period -> today's money
        BigDecimal targetToday = BigDecimal.valueOf(1_000_000).multiply(growth(10.0, e));
        assertThat(dto.targetAmountToday()).isEqualByComparingTo(targetToday.setScale(2, RoundingMode.HALF_UP));

        // No allocations: nothing saved yet, the full gap remains in today's money
        assertThat(dto.currentSavedToday()).isEqualByComparingTo("0.00");
        assertThat(dto.remainingGapToday()).isEqualByComparingTo(targetToday.setScale(2, RoundingMode.HALF_UP));
        assertThat(dto.completionPercent()).isEqualByComparingTo("0.00");

        // Expected scenario: the sample mean of 10% p.a., compounded from the
        // re-anchored target (baseline history is shared, scenarios differ
        // about the future)
        assertThat(dto.expected().scenarioName()).isEqualTo("Expected");
        assertThat(dto.expected().annualInflationPercent()).isEqualTo(10.0);
        assertThat(dto.expected().futureNominalTarget())
                .isEqualByComparingTo(targetToday.multiply(growth(10.0, n)).setScale(2, RoundingMode.HALF_UP));
        // Pessimistic = highest inflation (upper bound) inflates the target the most
        assertThat(dto.pessimistic().futureNominalTarget()).isGreaterThan(dto.expected().futureNominalTarget());
        assertThat(dto.optimistic().futureNominalTarget()).isLessThan(dto.expected().futureNominalTarget());
        // ... and erodes purchasing power the fastest
        assertThat(dto.pessimistic().purchasingPowerErosionPercent())
                .isGreaterThan(dto.expected().purchasingPowerErosionPercent());
        assertThat(dto.expected().purchasingPowerErosionPercent())
                .isGreaterThan(dto.optimistic().purchasingPowerErosionPercent());

        // Savings held without growth lose purchasing power: the real-indexed
        // plan pays C_0 x (1+r)^(n-1) during the final year
        BigDecimal monthly = targetToday.divide(BigDecimal.valueOf(n * 12.0), 10, RoundingMode.HALF_EVEN);
        assertThat(dto.requiredMonthlySavingsToday()).isEqualByComparingTo(monthly.setScale(2, RoundingMode.HALF_UP));
        assertThat(dto.requiredAnnualSavingsToday())
                .isEqualByComparingTo(targetToday.divide(BigDecimal.valueOf(n), 10, RoundingMode.HALF_EVEN).setScale(2, RoundingMode.HALF_UP));
        assertThat(dto.expected().finalYearMonthlyNominalContribution())
                .isEqualByComparingTo(monthly.multiply(growth(10.0, Math.max(0.0, n - 1.0))).setScale(2, RoundingMode.HALF_UP));
        // The final-year payment is the last year's payment, not the endpoint value
        assertThat(dto.expected().finalYearMonthlyNominalContribution())
                .isLessThan(monthly.multiply(growth(10.0, n)).setScale(2, RoundingMode.HALF_UP));

        // Trajectory: whole years 0..floor(n) plus the exact horizon end
        int lastWholeYear = (int) Math.floor(n);
        assertThat(dto.trajectory()).hasSize(lastWholeYear + 2);
        GoalTrajectoryPointDto first = dto.trajectory().get(0);
        assertThat(first.yearOffset()).isZero();
        assertThat(first.calendarYear()).isEqualTo(today.getYear());
        assertThat(first.realTargetToday()).isEqualByComparingTo(targetToday.setScale(2, RoundingMode.HALF_UP));
        assertThat(first.nominalTargetExpected()).isEqualByComparingTo(targetToday.setScale(2, RoundingMode.HALF_UP));
        for (int t = 1; t <= lastWholeYear; t++) {
            GoalTrajectoryPointDto previous = dto.trajectory().get(t - 1);
            GoalTrajectoryPointDto current = dto.trajectory().get(t);
            assertThat(current.yearOffset()).isEqualTo((double) t);
            assertThat(current.nominalTargetExpected()).isGreaterThan(previous.nominalTargetExpected());
            assertThat(current.realTargetToday()).isEqualByComparingTo(targetToday.setScale(2, RoundingMode.HALF_UP));
            assertThat(current.erodedCurrentSavingsExpected()).isEqualByComparingTo("0.00");
        }
    }

    // ------------------------------------------------------------------
    // Scenario 2: multi-currency + metal aggregation
    // ------------------------------------------------------------------

    @Test
    @DisplayName("Aggregates multi-currency accounts and NBU-valued metals in the goal currency")
    void aggregatesMultiCurrencyAccountsAndMetals() {
        LocalDate today = LocalDate.now();
        FinancialGoal goal = goal("Apartment", "500000", Currency.UAH, today.minusMonths(6), today.plusYears(5));
        CashAccount cashUah = cash(11L, "UAH Wallet", "100000", Currency.UAH);
        DepositAccount depositUsd = deposit(12L, "USD Deposit", "1000", "999000", Currency.USD);
        PreciousMetalAccount goldVault = gold(13L, "Gold Vault", "10.000");
        PreciousMetalAccount silverStack = silver(14L, "Silver Stack", "100.000");
        CashAccount eurWallet = cash(15L, "EUR Wallet", "300", Currency.EUR); // not allocated -> ignored
        attach(goal, cashUah, "100.0000");
        attach(goal, depositUsd, "50.0000");
        attach(goal, goldVault, "40.0000");
        attach(goal, silverStack, "100.0000");
        when(goalRepository.findByIdWithAllocations(2L)).thenReturn(Optional.of(goal));
        when(exchangeRateProviderService.getEffectiveRatesForDate(any()))
                .thenReturn(Map.of("USD", new BigDecimal("41.5"), "EUR", new BigDecimal("44.8")));
        when(nbuMetalPriceService.getLatestPrices()).thenReturn(List.of(
                price("XAU", GOLD_PER_OUNCE), price("XAG", SILVER_PER_OUNCE)));

        GoalProgressDto dto = service.getGoalProgress(2L);

        // 100,000 UAH + 1,000 USD x 50% (principal only - the 999,000 accrued
        // interest must not count) + 10 g gold x 40% + 100 g silver
        assertThat(dto.currentSavedToday()).isEqualByComparingTo("149067.95");
        assertThat(dto.remainingGapToday()).isEqualByComparingTo("350932.05");
        assertThat(dto.completionPercent()).isEqualByComparingTo("29.81");

        assertThat(dto.allocations()).hasSize(4);
        assertThat(rowValues(dto, "USD Deposit")).containsExactly("41500.00", "20750.00");
        assertThat(rowValues(dto, "Gold Vault")).containsExactly("54043.05", "21617.22");
        assertThat(rowValues(dto, "Silver Stack")).containsExactly("6700.73", "6700.73");
        assertThat(rowValues(dto, "UAH Wallet")).containsExactly("100000.00", "100000.00");
        assertThat(typeLabels(dto)).containsExactly("Cash", "Deposit", "Gold", "Silver");
        // every row carries the backing account's lifecycle status
        assertThat(statusLabels(dto)).containsExactly("ACTIVE", "ACTIVE", "ACTIVE", "ACTIVE");
        // unallocated EUR account never enters the rows
        assertThat(dto.allocations()).noneMatch(row -> "EUR Wallet".equals(row.accountName()));
    }

    @Test
    @DisplayName("A closed account is flagged in its allocation row while still listed")
    void closedAccountIsFlaggedInAllocationRow() {
        LocalDate today = LocalDate.now();
        FinancialGoal goal = goal("Deposit Goal", "100000", Currency.UAH, today, today.plusYears(2));
        DepositAccount closedDeposit = deposit(12L, "Old Deposit", "0", "0", Currency.UAH);
        closedDeposit.setStatus(AccountStatus.CLOSED); // closed at maturity, balance zero
        attach(goal, closedDeposit, "100.0000");
        when(goalRepository.findByIdWithAllocations(2L)).thenReturn(Optional.of(goal));
        when(exchangeRateProviderService.getEffectiveRatesForDate(any())).thenReturn(Map.of());
        when(nbuMetalPriceService.getLatestPrices()).thenReturn(List.of());

        GoalProgressDto dto = service.getGoalProgress(2L);

        // The row stays listed with its stored share, but the zero balance
        // contributes nothing and the status explains why
        assertThat(dto.allocations()).hasSize(1);
        assertThat(dto.allocations().get(0).accountStatus()).isEqualTo(AccountStatus.CLOSED);
        assertThat(dto.allocations().get(0).allocatedValueInGoalCurrency()).isEqualByComparingTo("0.00");
        assertThat(dto.currentSavedToday()).isEqualByComparingTo("0.00");
    }

    // ------------------------------------------------------------------
    // Scenario 3: gap and required savings
    // ------------------------------------------------------------------

    @Test
    @DisplayName("A fully funded foreign-currency goal shows zero gap, over-100% completion and zero required savings")
    void fullyFundedForeignCurrencyGoal() {
        LocalDate today = LocalDate.now();
        LocalDate baseline = today.minusYears(1);
        FinancialGoal goal = goal("Car", "10000", Currency.USD, baseline, today.plusYears(3));
        CashAccount uahWallet = cash(21L, "UAH Wallet", "415000", Currency.UAH);
        CashAccount usdWallet = cash(22L, "USD Wallet", "500", Currency.USD);
        attach(goal, uahWallet, "100.0000");
        attach(goal, usdWallet, "100.0000");
        when(goalRepository.findByIdWithAllocations(3L)).thenReturn(Optional.of(goal));
        when(exchangeRateProviderService.getEffectiveRatesForDate(any()))
                .thenReturn(Map.of("USD", new BigDecimal("41.5")));
        when(inflationEstimateService.getInflationEstimate(Currency.USD)).thenReturn(estimate(3.0, 1.0, 5.0));

        GoalProgressDto dto = service.getGoalProgress(3L);

        // UAH principal cross-converted into the USD goal currency: 415,000 / 41.5 = 10,000 USD
        assertThat(rowValues(dto, "UAH Wallet")).containsExactly("10000.00", "10000.00");
        assertThat(rowValues(dto, "USD Wallet")).containsExactly("500.00", "500.00");
        assertThat(dto.currentSavedToday()).isEqualByComparingTo("10500.00");
        // The 10,000 USD stated a year ago re-anchors to 10,300 today (3% mean);
        // savings of 10,500 overfund the re-anchored target
        double e = ChronoUnit.DAYS.between(baseline, today) / 365.0;
        double n = ChronoUnit.DAYS.between(today, today.plusYears(3)) / 365.0;
        BigDecimal targetToday = BigDecimal.valueOf(10_000).multiply(growth(3.0, e));
        assertThat(dto.targetAmountToday()).isEqualByComparingTo(targetToday.setScale(2, RoundingMode.HALF_UP));
        assertThat(dto.remainingGapToday()).isEqualByComparingTo("0.00");
        assertThat(dto.completionPercent())
                .isEqualByComparingTo(BigDecimal.valueOf(10_500).multiply(HUNDRED)
                        .divide(targetToday, 10, RoundingMode.HALF_EVEN).setScale(2, RoundingMode.HALF_UP));
        assertThat(dto.completionPercent()).isGreaterThan(new BigDecimal("100.00"));
        assertThat(dto.requiredMonthlySavingsToday()).isEqualByComparingTo("0.00");
        assertThat(dto.requiredAnnualSavingsToday()).isEqualByComparingTo("0.00");
        // The nominal target still grows with inflation even when the gap is closed.
        assertThat(dto.expected().futureNominalTarget())
                .isEqualByComparingTo(targetToday.multiply(growth(3.0, n)).setScale(2, RoundingMode.HALF_UP));
        assertThat(dto.expected().projectedPurchasingPowerOfCurrentSavings())
                .isEqualByComparingTo(BigDecimal.valueOf(10_500).divide(growth(3.0, n), 10, RoundingMode.HALF_EVEN).setScale(2, RoundingMode.HALF_UP));
        assertThat(dto.expected().finalYearMonthlyNominalContribution()).isEqualByComparingTo("0.00");
    }

    @Test
    @DisplayName("Required savings follow the Actual/365 gap formulas, including horizons shorter than a month")
    void computesRequiredSavingsOnShortHorizon() {
        LocalDate today = LocalDate.now();
        FinancialGoal goal = goal("Laptop", "50000", Currency.UAH, today, today.plusDays(20));
        attach(goal, cash(31L, "Savings", "12500", Currency.UAH), "100.0000");
        when(goalRepository.findByIdWithAllocations(4L)).thenReturn(Optional.of(goal));
        when(exchangeRateProviderService.getEffectiveRatesForDate(any())).thenReturn(Map.of());
        when(inflationEstimateService.getInflationEstimate(Currency.UAH)).thenReturn(estimate(8.0, 5.0, 11.0));

        GoalProgressDto dto = service.getGoalProgress(4L);

        double n = 20 / 365.0;
        assertThat(dto.remainingYears()).isCloseTo(n, within(1e-9));
        assertThat(dto.remainingGapToday()).isEqualByComparingTo("37500.00");
        assertThat(dto.completionPercent()).isEqualByComparingTo("25.00");
        // Horizon shorter than a month (n x 12 < 1): the whole gap is due in the first month
        assertThat(n * 12.0).isLessThan(1.0);
        assertThat(dto.requiredMonthlySavingsToday()).isEqualByComparingTo("37500.00");
        // Horizon shorter than a year: the whole gap is due within the horizon
        // (no annualized figure larger than the entire gap)
        assertThat(dto.requiredAnnualSavingsToday()).isEqualByComparingTo("37500.00");
    }

    @Test
    @DisplayName("A sub-year horizon of several months spreads the gap monthly and caps the annual figure")
    void subYearHorizonCapsAnnualRequirement() {
        LocalDate today = LocalDate.now();
        FinancialGoal goal = goal("Bike", "50000", Currency.UAH, today, today.plusMonths(6));
        attach(goal, cash(32L, "Savings", "12500", Currency.UAH), "100.0000");
        when(goalRepository.findByIdWithAllocations(4L)).thenReturn(Optional.of(goal));
        when(exchangeRateProviderService.getEffectiveRatesForDate(any())).thenReturn(Map.of());
        when(inflationEstimateService.getInflationEstimate(Currency.UAH)).thenReturn(estimate(8.0, 5.0, 11.0));

        GoalProgressDto dto = service.getGoalProgress(4L);

        double n = ChronoUnit.DAYS.between(today, today.plusMonths(6)) / 365.0;
        assertThat(n).isLessThan(1.0).isGreaterThan(0.4);
        assertThat(dto.remainingGapToday()).isEqualByComparingTo("37500.00");
        // Months >= 1: the gap spreads over the remaining months
        assertThat(n * 12.0).isGreaterThan(1.0);
        assertThat(dto.requiredMonthlySavingsToday())
                .isEqualByComparingTo(BigDecimal.valueOf(37_500)
                        .divide(BigDecimal.valueOf(n * 12.0), 10, RoundingMode.HALF_EVEN).setScale(2, RoundingMode.HALF_UP));
        // Years < 1: the annual requirement is capped at the whole gap
        assertThat(dto.requiredAnnualSavingsToday()).isEqualByComparingTo("37500.00");
    }

    @Test
    @DisplayName("A fractional horizon ends exactly on the target date and matches the scenario projections")
    void fractionalHorizonTrajectoryMatchesScenarioProjection() {
        LocalDate today = LocalDate.now();
        LocalDate targetDate = today.plusDays(401); // 1.0986... years
        FinancialGoal goal = goal("Trip", "100000", Currency.UAH, today, targetDate);
        attach(goal, cash(33L, "Savings", "40000", Currency.UAH), "100.0000");
        when(goalRepository.findByIdWithAllocations(4L)).thenReturn(Optional.of(goal));
        when(exchangeRateProviderService.getEffectiveRatesForDate(any())).thenReturn(Map.of());
        when(inflationEstimateService.getInflationEstimate(Currency.UAH)).thenReturn(estimate(10.0, 5.0, 15.0));

        GoalProgressDto dto = service.getGoalProgress(4L);

        double n = 401 / 365.0;
        assertThat(dto.remainingYears()).isCloseTo(n, within(1e-9));
        assertThat(n).isBetween(1.0, 2.0);
        // t = 0, t = 1 and the exact terminal point - no overshoot to t = 2
        assertThat(dto.trajectory()).hasSize(3);
        GoalTrajectoryPointDto terminal = dto.trajectory().get(2);
        assertThat(terminal.yearOffset()).isCloseTo(n, within(1e-9));
        assertThat(terminal.yearOffset()).isLessThan(2.0);
        assertThat(terminal.calendarYear()).isEqualTo(targetDate.getYear());
        // Terminal values equal the scenario projections' horizon row
        assertThat(terminal.nominalTargetExpected())
                .isEqualByComparingTo(dto.expected().futureNominalTarget());
        assertThat(terminal.nominalTargetPessimistic())
                .isEqualByComparingTo(dto.pessimistic().futureNominalTarget());
        assertThat(terminal.erodedCurrentSavingsExpected())
                .isEqualByComparingTo(dto.expected().projectedPurchasingPowerOfCurrentSavings());
        // The whole-year point before it stays below the horizon values
        assertThat(dto.trajectory().get(1).yearOffset()).isEqualTo(1.0);
        assertThat(dto.trajectory().get(1).nominalTargetExpected())
                .isLessThan(terminal.nominalTargetExpected());
    }

    @Test
    @DisplayName("An exact whole-year horizon uses exact BigDecimal powers and adds no fractional terminal point")
    void integerHorizonUsesExactBigDecimalPowers() {
        LocalDate today = LocalDate.now();
        FinancialGoal goal = goal("Apartment", "1000000", Currency.UAH, today, today.plusDays(1095)); // 3.0 years
        when(goalRepository.findByIdWithAllocations(4L)).thenReturn(Optional.of(goal));
        when(inflationEstimateService.getInflationEstimate(Currency.UAH)).thenReturn(estimate(10.0, 5.0, 15.0));

        GoalProgressDto dto = service.getGoalProgress(4L);

        assertThat(dto.remainingYears()).isCloseTo(3.0, within(1e-9));
        // (1.10)^3 = 1.331 exactly, (1.15)^3 = 1.520875 exactly
        assertThat(dto.expected().futureNominalTarget()).isEqualByComparingTo("1331000.00");
        assertThat(dto.pessimistic().futureNominalTarget()).isEqualByComparingTo("1520875.00");
        assertThat(dto.optimistic().futureNominalTarget()).isEqualByComparingTo("1157625.00");
        // t = 0..3 only; the terminal whole-year point already equals the projection
        assertThat(dto.trajectory()).hasSize(4);
        assertThat(dto.trajectory().get(3).yearOffset()).isEqualTo(3.0);
        assertThat(dto.trajectory().get(3).nominalTargetExpected())
                .isEqualByComparingTo(dto.expected().futureNominalTarget());
        // Final-year monthly: C_0 x (1+r)^(n-1) = 27,777.77... x 1.21
        assertThat(dto.expected().finalYearMonthlyNominalContribution())
                .isEqualByComparingTo(BigDecimal.valueOf(1_000_000).divide(BigDecimal.valueOf(36.0), 10, RoundingMode.HALF_EVEN)
                        .multiply(new BigDecimal("1.2100000000")).setScale(2, RoundingMode.HALF_UP));
    }

    @Test
    @DisplayName("Elapsed inflation re-anchors a stale baseline target into today's money")
    void baselineDriftReAnchorsTargetToToday() {
        LocalDate today = LocalDate.now();
        LocalDate baseline = today.minusYears(2);
        FinancialGoal goal = goal("Stale Goal", "1000000", Currency.UAH, baseline, today.plusYears(1));
        attach(goal, cash(34L, "Savings", "1000000", Currency.UAH), "100.0000");
        when(goalRepository.findByIdWithAllocations(4L)).thenReturn(Optional.of(goal));
        when(exchangeRateProviderService.getEffectiveRatesForDate(any())).thenReturn(Map.of());
        when(inflationEstimateService.getInflationEstimate(Currency.UAH)).thenReturn(estimate(10.0, 5.0, 15.0));

        GoalProgressDto dto = service.getGoalProgress(4L);

        double e = ChronoUnit.DAYS.between(baseline, today) / 365.0;
        double n = ChronoUnit.DAYS.between(today, today.plusYears(1)) / 365.0;
        BigDecimal targetToday = BigDecimal.valueOf(1_000_000).multiply(growth(10.0, e));
        // The stored 1,000,000 from two years ago is worth more in today's prices
        assertThat(dto.targetAmountToday()).isEqualByComparingTo(targetToday.setScale(2, RoundingMode.HALF_UP));
        assertThat(dto.targetAmountToday()).isGreaterThan(new BigDecimal("1000000.00"));
        // The saved 1,000,000 no longer covers the re-anchored target: the gap
        // is exactly the elapsed-inflation uplift and the completion drops
        assertThat(dto.remainingGapToday())
                .isEqualByComparingTo(targetToday.subtract(BigDecimal.valueOf(1_000_000)).setScale(2, RoundingMode.HALF_UP));
        assertThat(dto.remainingGapToday()).isGreaterThan(new BigDecimal("0.00"));
        assertThat(dto.completionPercent())
                .isEqualByComparingTo(HUNDRED.multiply(BigDecimal.valueOf(1_000_000))
                        .divide(targetToday, 10, RoundingMode.HALF_EVEN).setScale(2, RoundingMode.HALF_UP));
        assertThat(dto.completionPercent()).isLessThan(new BigDecimal("100.00"));
        assertThat(dto.baselineDate()).isEqualTo(baseline);
        // Scenarios compound the re-anchored target over the remaining horizon
        assertThat(dto.expected().futureNominalTarget())
                .isEqualByComparingTo(targetToday.multiply(growth(10.0, n)).setScale(2, RoundingMode.HALF_UP));
        assertThat(dto.optimistic().futureNominalTarget())
                .isEqualByComparingTo(targetToday.multiply(growth(5.0, n)).setScale(2, RoundingMode.HALF_UP));
        assertThat(dto.pessimistic().futureNominalTarget())
                .isEqualByComparingTo(targetToday.multiply(growth(15.0, n)).setScale(2, RoundingMode.HALF_UP));
    }

    @Test
    @DisplayName("Without an inflation estimate the stored baseline amount is used unadjusted")
    void withoutEstimateNoBaselineAdjustment() {
        LocalDate today = LocalDate.now();
        LocalDate baseline = today.minusYears(2);
        FinancialGoal goal = goal("No-Estimate Stale", "100000", Currency.UAH, baseline, today.plusYears(1));
        when(goalRepository.findByIdWithAllocations(4L)).thenReturn(Optional.of(goal));
        when(inflationEstimateService.getInflationEstimate(Currency.UAH)).thenReturn(null);

        GoalProgressDto dto = service.getGoalProgress(4L);

        assertThat(dto.inflationAvailable()).isFalse();
        assertThat(dto.targetAmountToday()).isEqualByComparingTo("100000.00");
        assertThat(dto.remainingGapToday()).isEqualByComparingTo("100000.00");
        assertThat(dto.expected()).isNull();
    }

    @Test
    @DisplayName("An overdue goal has a zero horizon: no annual requirement and a single trajectory point")
    void overdueGoalHasZeroHorizon() {
        LocalDate today = LocalDate.now();
        LocalDate baseline = today.minusYears(2);
        FinancialGoal goal = goal("Old Goal", "50000", Currency.UAH, baseline, today.minusDays(1));
        attach(goal, cash(41L, "Savings", "10000", Currency.UAH), "100.0000");
        when(goalRepository.findByIdWithAllocations(5L)).thenReturn(Optional.of(goal));
        when(exchangeRateProviderService.getEffectiveRatesForDate(any())).thenReturn(Map.of());
        when(nbuMetalPriceService.getLatestPrices()).thenReturn(List.of());
        when(inflationEstimateService.getInflationEstimate(Currency.UAH)).thenReturn(estimate(8.0, 5.0, 11.0));

        GoalProgressDto dto = service.getGoalProgress(5L);

        assertThat(dto.remainingYears()).isZero();
        // The stale 50,000 re-anchors to today's money over the elapsed 2 years (8% mean)
        double e = ChronoUnit.DAYS.between(baseline, today) / 365.0;
        BigDecimal targetToday = BigDecimal.valueOf(50_000).multiply(growth(8.0, e));
        assertThat(dto.targetAmountToday()).isEqualByComparingTo(targetToday.setScale(2, RoundingMode.HALF_UP));
        assertThat(dto.remainingGapToday())
                .isEqualByComparingTo(targetToday.subtract(BigDecimal.valueOf(10_000)).setScale(2, RoundingMode.HALF_UP));
        assertThat(dto.completionPercent())
                .isEqualByComparingTo(HUNDRED.multiply(BigDecimal.valueOf(10_000))
                        .divide(targetToday, 10, RoundingMode.HALF_EVEN).setScale(2, RoundingMode.HALF_UP));
        assertThat(dto.requiredAnnualSavingsToday()).isNull(); // no time remains for a per-year plan
        assertThat(dto.requiredMonthlySavingsToday())
                .isEqualByComparingTo(targetToday.subtract(BigDecimal.valueOf(10_000)).setScale(2, RoundingMode.HALF_UP)); // due immediately
        // (1+r)^0 = 1: nominal target equals the re-anchored real target, erosion is zero, one trajectory point
        assertThat(dto.expected().futureNominalTarget()).isEqualByComparingTo(targetToday.setScale(2, RoundingMode.HALF_UP));
        assertThat(dto.expected().purchasingPowerErosionPercent()).isEqualByComparingTo("0.00");
        assertThat(dto.trajectory()).hasSize(1);
        assertThat(dto.trajectory().get(0).nominalTargetExpected()).isEqualByComparingTo(targetToday.setScale(2, RoundingMode.HALF_UP));
        assertThat(dto.trajectory().get(0).erodedCurrentSavingsExpected()).isEqualByComparingTo("10000.00");
    }

    // ------------------------------------------------------------------
    // Scenario 4: graceful degradation
    // ------------------------------------------------------------------

    @Test
    @DisplayName("Without an inflation estimate the scenarios degrade to null while the real-money summary stays intact")
    void degradesGracefullyWithoutInflationEstimate() {
        LocalDate today = LocalDate.now();
        FinancialGoal goal = goal("No-Estimate Goal", "100000", Currency.UAH, today, today.plusYears(2));
        attach(goal, cash(51L, "Savings", "40000", Currency.UAH), "100.0000");
        when(goalRepository.findByIdWithAllocations(6L)).thenReturn(Optional.of(goal));
        when(exchangeRateProviderService.getEffectiveRatesForDate(any())).thenReturn(Map.of());
        when(nbuMetalPriceService.getLatestPrices()).thenReturn(List.of());
        when(inflationEstimateService.getInflationEstimate(Currency.UAH)).thenReturn(null); // no offline fallback

        GoalProgressDto dto = service.getGoalProgress(6L);

        assertThat(dto.inflationAvailable()).isFalse();
        assertThat(dto.inflationEstimate()).isNull();
        assertThat(dto.pessimistic()).isNull();
        assertThat(dto.expected()).isNull();
        assertThat(dto.optimistic()).isNull();
        // The real-money summary is unaffected
        assertThat(dto.currentSavedToday()).isEqualByComparingTo("40000.00");
        assertThat(dto.remainingGapToday()).isEqualByComparingTo("60000.00");
        assertThat(dto.completionPercent()).isEqualByComparingTo("40.00");
        // The trajectory keeps the inflation-independent real target line
        assertThat(dto.trajectory()).isNotEmpty();
        assertThat(dto.trajectory().get(0).realTargetToday()).isEqualByComparingTo("100000.00");
        assertThat(dto.trajectory().get(0).nominalTargetExpected()).isNull();
        assertThat(dto.trajectory().get(0).erodedCurrentSavingsExpected()).isNull();
    }

    @Test
    @DisplayName("A missing NBU metal price blocks the savings total instead of showing a partial sum")
    void missingMetalPriceBlocksTotals() {
        LocalDate today = LocalDate.now();
        FinancialGoal goal = goal("Gold-Backed Goal", "100000", Currency.UAH, today, today.plusYears(5));
        attach(goal, cash(61L, "Savings", "20000", Currency.UAH), "100.0000");
        attach(goal, gold(62L, "Gold Vault", "5.000"), "100.0000");
        when(goalRepository.findByIdWithAllocations(7L)).thenReturn(Optional.of(goal));
        when(exchangeRateProviderService.getEffectiveRatesForDate(any())).thenReturn(Map.of());
        when(nbuMetalPriceService.getLatestPrices()).thenReturn(List.of()); // no XAU price stored
        when(inflationEstimateService.getInflationEstimate(Currency.UAH)).thenReturn(estimate(8.0, 5.0, 11.0));

        GoalProgressDto dto = service.getGoalProgress(7L);

        // The cash row is valable, the gold row is not
        assertThat(rowValues(dto, "Savings")).containsExactly("20000.00", "20000.00");
        assertThat(dto.allocations().get(1).rawAccountValueInGoalCurrency()).isNull();
        assertThat(dto.allocations().get(1).allocatedValueInGoalCurrency()).isNull();
        // ... so no total is shown at all
        assertThat(dto.currentSavedToday()).isNull();
        assertThat(dto.remainingGapToday()).isNull();
        assertThat(dto.completionPercent()).isNull();
        assertThat(dto.requiredMonthlySavingsToday()).isNull();
        assertThat(dto.requiredAnnualSavingsToday()).isNull();
        // Rate-only scenario figures survive: nominal target and erosion
        assertThat(dto.inflationAvailable()).isTrue();
        assertThat(dto.expected().futureNominalTarget()).isNotNull();
        assertThat(dto.expected().purchasingPowerErosionPercent()).isNotNull();
        assertThat(dto.expected().projectedPurchasingPowerOfCurrentSavings()).isNull();
        assertThat(dto.expected().finalYearMonthlyNominalContribution()).isNull();
        // Trajectory keeps the nominal series, drops the eroded-savings series
        assertThat(dto.trajectory().get(0).nominalTargetExpected()).isNotNull();
        assertThat(dto.trajectory().get(0).erodedCurrentSavingsExpected()).isNull();
    }

    @Test
    @DisplayName("A rate-provider outage does not break UAH-only valuations")
    void rateOutageDoesNotBreakUahOnlyValuation() {
        LocalDate today = LocalDate.now();
        FinancialGoal goal = goal("Resilient Goal", "100000", Currency.UAH, today, today.plusYears(3));
        attach(goal, cash(71L, "Savings", "40000", Currency.UAH), "100.0000");
        attach(goal, gold(72L, "Gold Coin", "1.000"), "100.0000");
        when(goalRepository.findByIdWithAllocations(8L)).thenReturn(Optional.of(goal));
        when(exchangeRateProviderService.getEffectiveRatesForDate(any()))
                .thenThrow(new RuntimeException("NBU API down"));
        when(nbuMetalPriceService.getLatestPrices()).thenReturn(List.of(price("XAU", GOLD_PER_OUNCE)));

        GoalProgressDto dto = service.getGoalProgress(8L);

        // UAH cash (rate 1) and the UAH-priced metal need no exchange rate
        assertThat(dto.currentSavedToday()).isEqualByComparingTo("45404.31"); // 40,000 + 1 g x 5,404.3052
        assertThat(dto.remainingGapToday()).isEqualByComparingTo("54595.69");
        assertThat(rowValues(dto, "Gold Coin")).containsExactly("5404.31", "5404.31");
    }

    @Test
    @DisplayName("A missing exchange rate leaves the foreign account unvalued and blocks the totals")
    void missingRateBlocksForeignAccountTotals() {
        LocalDate today = LocalDate.now();
        FinancialGoal goal = goal("USD Goal", "10000", Currency.USD, today, today.plusYears(2));
        attach(goal, cash(81L, "UAH Wallet", "415000", Currency.UAH), "100.0000");
        attach(goal, cash(82L, "USD Wallet", "500", Currency.USD), "100.0000");
        when(goalRepository.findByIdWithAllocations(9L)).thenReturn(Optional.of(goal));
        when(exchangeRateProviderService.getEffectiveRatesForDate(any())).thenReturn(Map.of()); // no USD rate
        when(nbuMetalPriceService.getLatestPrices()).thenReturn(List.of());

        GoalProgressDto dto = service.getGoalProgress(9L);

        // Without the USD rate nothing can be expressed in the USD goal currency -
        // even the UAH row stays null instead of a misleading partial conversion
        assertThat(dto.allocations().get(0).rawAccountValueInGoalCurrency()).isNull();
        assertThat(dto.allocations().get(1).rawAccountValueInGoalCurrency()).isNull();
        assertThat(dto.currentSavedToday()).isNull();
        assertThat(dto.remainingGapToday()).isNull();
        assertThat(dto.completionPercent()).isNull();
    }

    // ------------------------------------------------------------------
    // Scenario 5: write-side validation and overbooking
    // ------------------------------------------------------------------

    @Test
    @DisplayName("Creating an allocation that would overbook the account is rejected")
    void rejectsOverbookingOnCreate() {
        when(accountService.getAccountById(5L)).thenReturn(cash(5L, "Joint Savings", "10000", Currency.UAH));
        when(allocationRepository.sumAllocationPercentByAccountId(5L)).thenReturn(new BigDecimal("60.0000"));

        FinancialGoalFormDto form = form("Trip", "5000", Currency.UAH, LocalDate.now().plusYears(1), alloc(5L, "50.0000"));
        assertThatThrownBy(() -> store.createGoal(form))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("60.0000");
        verify(goalRepository, never()).save(any());
    }

    @Test
    @DisplayName("Updating a goal may reuse its own allocation share without overbooking")
    void updateCanReuseOwnShare() {
        LocalDate today = LocalDate.now();
        FinancialGoal existing = goal("Trip", "5000", Currency.UAH, today.minusMonths(1), today.plusYears(1));
        existing.setId(7L);
        CashAccount account = cash(5L, "Joint Savings", "10000", Currency.UAH);
        attach(existing, account, "60.0000");
        when(goalRepository.findByIdWithAllocations(7L)).thenReturn(Optional.of(existing));
        when(accountService.getAccountById(5L)).thenReturn(account);
        when(allocationRepository.sumAllocationPercentByAccountId(5L)).thenReturn(new BigDecimal("60.0000"));
        when(goalRepository.save(any(FinancialGoal.class))).thenAnswer(invocation -> invocation.getArgument(0));

        FinancialGoal saved = store.updateGoal(7L,
                form("Trip", "6000", Currency.UAH, today.plusYears(1), alloc(5L, "70.0000")));

        assertThat(saved.getAllocations()).hasSize(1);
        assertThat(saved.getAllocations().get(0).getAllocationPercent()).isEqualByComparingTo("70.0000");
        assertThat(saved.getTargetAmountToday()).isEqualByComparingTo("6000");
    }

    @Test
    @DisplayName("Invalid allocation percentages, duplicate accounts and unknown accounts are rejected")
    void rejectsInvalidAllocations() {
        when(accountService.getAccountById(5L)).thenReturn(cash(5L, "Joint Savings", "10000", Currency.UAH));
        when(allocationRepository.sumAllocationPercentByAccountId(5L)).thenReturn(new BigDecimal("0.0000"));
        LocalDate deadline = LocalDate.now().plusYears(1);

        assertThatThrownBy(() -> store.createGoal(form("G", "1000", Currency.UAH, deadline, alloc(5L, "150"))))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> store.createGoal(form("G", "1000", Currency.UAH, deadline, alloc(5L, "0"))))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> store.createGoal(form("G", "1000", Currency.UAH, deadline, alloc(5L, "-10"))))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> store.createGoal(form("G", "1000", Currency.UAH, deadline, alloc(5L, "30"), alloc(5L, "30"))))
                .isInstanceOf(IllegalArgumentException.class);
        verify(goalRepository, never()).save(any());

        when(accountService.getAccountById(99L)).thenThrow(new AccountNotFoundException("Account not found: 99"));
        assertThatThrownBy(() -> store.createGoal(form("G", "1000", Currency.UAH, deadline, alloc(99L, "50"))))
                .isInstanceOf(AccountNotFoundException.class);
    }

    @Test
    @DisplayName("Basic form validation rejects blank names, oversized fields and non-future target dates")
    void rejectsInvalidForms() {
        LocalDate deadline = LocalDate.now().plusYears(1);
        assertThatThrownBy(() -> store.createGoal(form(" ", "1000", Currency.UAH, deadline)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> store.createGoal(form("A".repeat(101), "1000", Currency.UAH, deadline)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> store.createGoal(form("Goal", "1000", Currency.UAH, LocalDate.now())))
                .isInstanceOf(IllegalArgumentException.class); // deadline must be in the future
        assertThatThrownBy(() -> store.createGoal(goalForm("Goal", "d".repeat(501), new BigDecimal("1000"), Currency.UAH, deadline, null, List.of())))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> store.createGoal(goalForm("Goal", null, new BigDecimal("-1"), Currency.UAH, deadline, null, List.of())))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> store.createGoal(goalForm("Goal", null, new BigDecimal("1000"), null, deadline, null, List.of())))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("updateGoal and deleteGoal fail loudly for unknown goals")
    void unknownGoalOperationsFail() {
        when(goalRepository.findByIdWithAllocations(42L)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> store.updateGoal(42L, form("G", "1000", Currency.UAH, LocalDate.now().plusYears(1))))
                .isInstanceOf(GoalNotFoundException.class);
        assertThatThrownBy(() -> service.getGoalProgress(42L))
                .isInstanceOf(GoalNotFoundException.class);

        when(goalRepository.existsById(42L)).thenReturn(false);
        assertThatThrownBy(() -> store.deleteGoal(42L)).isInstanceOf(GoalNotFoundException.class);

        when(goalRepository.existsById(1L)).thenReturn(true);
        store.deleteGoal(1L);
        verify(goalRepository).deleteById(1L);
    }

    @Test
    @DisplayName("getRemainingAllocatablePercent subtracts the excluded goal's own share")
    void remainingAllocatablePercentExcludesOwnGoal() {
        when(accountService.getAccountById(5L)).thenReturn(cash(5L, "Joint Savings", "10000", Currency.UAH));
        FinancialGoal first = goal("First", "100", Currency.UAH, LocalDate.now(), LocalDate.now().plusYears(1));
        first.setId(1L);
        FinancialGoal second = goal("Second", "100", Currency.UAH, LocalDate.now(), LocalDate.now().plusYears(1));
        second.setId(2L);
        CashAccount account = cash(5L, "Joint Savings", "10000", Currency.UAH);
        GoalAccountAllocation firstShare = new GoalAccountAllocation(first, account, new BigDecimal("60.0000"), LocalDate.now());
        GoalAccountAllocation secondShare = new GoalAccountAllocation(second, account, new BigDecimal("40.0000"), LocalDate.now());
        when(allocationRepository.findByAccountId(5L)).thenReturn(List.of(firstShare, secondShare));

        assertThat(service.getRemainingAllocatablePercent(5L, 1L)).isEqualByComparingTo("60.0000"); // 100 - 40
        assertThat(service.getRemainingAllocatablePercent(5L, null)).isEqualByComparingTo("0.0000"); // 100 - 100

        when(accountService.getAccountById(77L)).thenThrow(new AccountNotFoundException("Account not found: 77"));
        assertThatThrownBy(() -> service.getRemainingAllocatablePercent(77L, null))
                .isInstanceOf(AccountNotFoundException.class);
    }

    @Test
    @DisplayName("getAllGoalProgress projects every goal and skips the valuation context without allocations")
    void projectsAllGoals() {
        LocalDate today = LocalDate.now();
        FinancialGoal withoutAllocations = goal("Empty", "1000", Currency.UAH, today, today.plusYears(1));
        withoutAllocations.setId(1L);
        FinancialGoal withAllocations = goal("Funded", "1000", Currency.UAH, today, today.plusYears(1));
        withAllocations.setId(2L);
        attach(withAllocations, cash(91L, "Savings", "600", Currency.UAH), "100.0000");
        when(goalRepository.findAllWithAllocations()).thenReturn(List.of(withoutAllocations, withAllocations));
        when(exchangeRateProviderService.getEffectiveRatesForDate(any())).thenReturn(Map.of());
        when(nbuMetalPriceService.getLatestPrices()).thenReturn(List.of());

        List<GoalProgressDto> all = service.getAllGoalProgress();

        assertThat(all).hasSize(2);
        assertThat(all.get(0).id()).isEqualTo(1L);
        assertThat(all.get(0).currentSavedToday()).isEqualByComparingTo("0.00");
        assertThat(all.get(1).currentSavedToday()).isEqualByComparingTo("600.00");
        assertThat(all.get(1).remainingGapToday()).isEqualByComparingTo("400.00");
    }

    @Test
    @DisplayName("Changing a goal's target amount re-anchors the baseline; editing without an amount change does not")
    void updateGoalRefreshesBaselineOnlyWhenAmountChanges() {
        LocalDate today = LocalDate.now();
        FinancialGoal existing = goal("Trip", "5000", Currency.UAH, today.minusYears(1), today.plusYears(1));
        existing.setId(7L);
        assertThat(existing.getBaselineDate()).isEqualTo(today.minusYears(1)); // anchored at creation
        when(goalRepository.findByIdWithAllocations(7L)).thenReturn(Optional.of(existing));
        when(goalRepository.save(any(FinancialGoal.class))).thenAnswer(invocation -> invocation.getArgument(0));

        // Amount change: the user re-states today's cost -> anchor moves to today
        FinancialGoal afterAmountChange = store.updateGoal(7L,
                form("Trip", "6000", Currency.UAH, today.plusYears(1)));
        assertThat(afterAmountChange.getTargetAmountToday()).isEqualByComparingTo("6000");
        assertThat(afterAmountChange.getBaselineDate()).isEqualTo(today);

        // Unrelated edit (name only) after re-anchoring to 3 months ago: anchor untouched
        afterAmountChange.setBaselineDate(today.minusMonths(3));
        FinancialGoal afterNameChange = store.updateGoal(7L,
                form("Renamed Trip", "6000", Currency.UAH, today.plusYears(1)));
        assertThat(afterNameChange.getBaselineDate()).isEqualTo(today.minusMonths(3));
    }

    @Test
    @DisplayName("Closing a deposit migrates an active goal's full share onto the receiving account")
    void migratesFullShareToReceivingAccount() {
        LocalDate today = LocalDate.now();
        FinancialGoal goalA = goal("Retirement", "100", Currency.UAH, today, today.plusYears(1));
        goalA.setId(1L);
        DepositAccount closedDeposit = deposit(10L, "Closed Deposit", "0", "0", Currency.UAH);
        CashAccount receiving = cash(20L, "Wallet", "1000", Currency.UAH);
        GoalAccountAllocation row = new GoalAccountAllocation(goalA, closedDeposit, new BigDecimal("60.0000"), today);
        row.setId(100L);
        when(accountService.getAccountById(20L)).thenReturn(receiving);
        when(allocationRepository.findByAccountId(10L)).thenReturn(List.of(row));
        when(allocationRepository.sumAllocationPercentByAccountId(20L)).thenReturn(new BigDecimal("0.0000"));
        when(allocationRepository.findByGoalIdAndAccountId(1L, 20L)).thenReturn(Optional.empty());

        BigDecimal migrated = store.migrateClosedDepositAllocations(10L, 20L);

        assertThat(migrated).isEqualByComparingTo("60.0000");
        ArgumentCaptor<GoalAccountAllocation> saved = ArgumentCaptor.forClass(GoalAccountAllocation.class);
        verify(allocationRepository).save(saved.capture());
        assertThat(saved.getValue().getGoal()).isSameAs(goalA);
        assertThat(saved.getValue().getAccount()).isSameAs(receiving);
        assertThat(saved.getValue().getAllocationPercent()).isEqualByComparingTo("60.0000");
        verify(allocationRepository).delete(row); // fully moved: the stale row goes away
    }

    @Test
    @DisplayName("Migration moves only the receiving account's free allocation percent")
    void migratesOnlyUpToFreePercentOfReceiver() {
        LocalDate today = LocalDate.now();
        FinancialGoal goalA = goal("Retirement", "100", Currency.UAH, today, today.plusYears(1));
        goalA.setId(1L);
        DepositAccount closedDeposit = deposit(10L, "Closed Deposit", "0", "0", Currency.UAH);
        CashAccount receiving = cash(20L, "Wallet", "1000", Currency.UAH);
        GoalAccountAllocation row = new GoalAccountAllocation(goalA, closedDeposit, new BigDecimal("60.0000"), today);
        row.setId(100L);
        when(accountService.getAccountById(20L)).thenReturn(receiving);
        when(allocationRepository.findByAccountId(10L)).thenReturn(List.of(row));
        // 70% of the receiver are already booked by other goals: 30% fit
        when(allocationRepository.sumAllocationPercentByAccountId(20L)).thenReturn(new BigDecimal("70.0000"));
        when(allocationRepository.findByGoalIdAndAccountId(1L, 20L)).thenReturn(Optional.empty());

        BigDecimal migrated = store.migrateClosedDepositAllocations(10L, 20L);

        assertThat(migrated).isEqualByComparingTo("30.0000");
        ArgumentCaptor<GoalAccountAllocation> saved = ArgumentCaptor.forClass(GoalAccountAllocation.class);
        verify(allocationRepository, times(2)).save(saved.capture());
        // the re-pointed share lands on the receiving account...
        assertThat(saved.getAllValues().get(0).getAccount()).isSameAs(receiving);
        assertThat(saved.getAllValues().get(0).getAllocationPercent()).isEqualByComparingTo("30.0000");
        // ...and the row keeps its unmoved leftover on the closed deposit
        assertThat(saved.getAllValues().get(1)).isSameAs(row);
        assertThat(row.getAllocationPercent()).isEqualByComparingTo("30.0000");
        verify(allocationRepository, never()).delete(any(GoalAccountAllocation.class));
    }

    @Test
    @DisplayName("Migration merges into an existing (goal, receiver) allocation pair instead of duplicating")
    void mergesMigratedShareIntoExistingAllocation() {
        LocalDate today = LocalDate.now();
        FinancialGoal goalA = goal("Retirement", "100", Currency.UAH, today, today.plusYears(1));
        goalA.setId(1L);
        DepositAccount closedDeposit = deposit(10L, "Closed Deposit", "0", "0", Currency.UAH);
        CashAccount receiving = cash(20L, "Wallet", "1000", Currency.UAH);
        GoalAccountAllocation closedRow = new GoalAccountAllocation(goalA, closedDeposit, new BigDecimal("30.0000"), today);
        closedRow.setId(100L);
        GoalAccountAllocation existingOnReceiver = new GoalAccountAllocation(goalA, receiving, new BigDecimal("20.0000"), today);
        existingOnReceiver.setId(200L);
        when(accountService.getAccountById(20L)).thenReturn(receiving);
        when(allocationRepository.findByAccountId(10L)).thenReturn(List.of(closedRow));
        when(allocationRepository.sumAllocationPercentByAccountId(20L)).thenReturn(new BigDecimal("20.0000"));
        when(allocationRepository.findByGoalIdAndAccountId(1L, 20L)).thenReturn(Optional.of(existingOnReceiver));

        BigDecimal migrated = store.migrateClosedDepositAllocations(10L, 20L);

        assertThat(migrated).isEqualByComparingTo("30.0000");
        // the existing pair row is updated in place: 20% + 30% = 50%
        assertThat(existingOnReceiver.getAllocationPercent()).isEqualByComparingTo("50.0000");
        verify(allocationRepository).save(existingOnReceiver);
        verify(allocationRepository).delete(closedRow);
        verify(allocationRepository, never()).save(argThat((GoalAccountAllocation a) -> a != null && a.getId() == null));
    }

    @Test
    @DisplayName("Migration is greedy in allocation-id order across several goals")
    void migratesGreedyAcrossSeveralGoals() {
        LocalDate today = LocalDate.now();
        FinancialGoal goalA = goal("First", "100", Currency.UAH, today, today.plusYears(1));
        goalA.setId(1L);
        FinancialGoal goalB = goal("Second", "100", Currency.UAH, today, today.plusYears(1));
        goalB.setId(2L);
        DepositAccount closedDeposit = deposit(10L, "Closed Deposit", "0", "0", Currency.UAH);
        CashAccount receiving = cash(20L, "Wallet", "1000", Currency.UAH);
        GoalAccountAllocation rowA = new GoalAccountAllocation(goalA, closedDeposit, new BigDecimal("60.0000"), today);
        rowA.setId(1L);
        GoalAccountAllocation rowB = new GoalAccountAllocation(goalB, closedDeposit, new BigDecimal("60.0000"), today);
        rowB.setId(2L);
        when(accountService.getAccountById(20L)).thenReturn(receiving);
        when(allocationRepository.findByAccountId(10L)).thenReturn(List.of(rowB, rowA)); // unsorted on purpose
        when(allocationRepository.sumAllocationPercentByAccountId(20L)).thenReturn(new BigDecimal("0.0000"));
        when(allocationRepository.findByGoalIdAndAccountId(1L, 20L)).thenReturn(Optional.empty());
        when(allocationRepository.findByGoalIdAndAccountId(2L, 20L)).thenReturn(Optional.empty());

        BigDecimal migrated = store.migrateClosedDepositAllocations(10L, 20L);

        // goal A (lower id) moves its full 60%, goal B only the 40% that still fit
        assertThat(migrated).isEqualByComparingTo("100.0000");
        assertThat(rowB.getAllocationPercent()).isEqualByComparingTo("20.0000");
        verify(allocationRepository).delete(rowA);
        verify(allocationRepository, never()).delete(rowB);
        ArgumentCaptor<GoalAccountAllocation> saved = ArgumentCaptor.forClass(GoalAccountAllocation.class);
        verify(allocationRepository, times(3)).save(saved.capture());
        assertThat(saved.getAllValues().get(0).getGoal()).isSameAs(goalA);
        assertThat(saved.getAllValues().get(0).getAllocationPercent()).isEqualByComparingTo("60.0000");
        assertThat(saved.getAllValues().get(1).getGoal()).isSameAs(goalB);
        assertThat(saved.getAllValues().get(1).getAllocationPercent()).isEqualByComparingTo("40.0000");
        assertThat(saved.getAllValues().get(2)).isSameAs(rowB); // leftover 20% stays on the closed deposit
    }

    @Test
    @DisplayName("Migration skips goals that are not ACTIVE and accounts without allocations")
    void migrationSkipsInactiveGoalsAndEmptyAccounts() {
        LocalDate today = LocalDate.now();
        FinancialGoal paused = goal("Paused", "100", Currency.UAH, today, today.plusYears(1));
        paused.setId(1L);
        paused.setStatus(GoalStatus.PAUSED);
        DepositAccount closedDeposit = deposit(10L, "Closed Deposit", "0", "0", Currency.UAH);
        CashAccount receiving = cash(20L, "Wallet", "1000", Currency.UAH);
        GoalAccountAllocation pausedRow = new GoalAccountAllocation(paused, closedDeposit, new BigDecimal("60.0000"), today);
        pausedRow.setId(1L);
        when(accountService.getAccountById(20L)).thenReturn(receiving);
        when(allocationRepository.findByAccountId(10L)).thenReturn(List.of(pausedRow));
        when(allocationRepository.sumAllocationPercentByAccountId(20L)).thenReturn(new BigDecimal("0.0000"));

        assertThat(store.migrateClosedDepositAllocations(10L, 20L)).isEqualByComparingTo("0.0000");
        verify(allocationRepository, never()).save(any(GoalAccountAllocation.class));
        verify(allocationRepository, never()).delete(any(GoalAccountAllocation.class));

        // no allocations at all: nothing to migrate, no overbooking query
        when(allocationRepository.findByAccountId(11L)).thenReturn(List.of());
        assertThat(store.migrateClosedDepositAllocations(11L, 20L)).isEqualByComparingTo("0.0000");
        verify(allocationRepository, never()).save(any(GoalAccountAllocation.class));
    }

    // ------------------------------------------------------------------
    // Test fixtures and math helpers
    // ------------------------------------------------------------------

    /** Bootstrap estimate fixture: (sample mean, lower bound, upper bound). */
    private static InflationEstimateDto estimate(double mean, double lower, double upper) {
        return new InflationEstimateDto(mean, lower, upper, 0.8, 0.95, 10_000, 20, 2005, 2025, "test series");
    }

    private static NbuMetalPrice price(String valCode, String ratePerUnit) {
        return new NbuMetalPrice(PRICE_DATE, valCode, null, null, null, new BigDecimal(ratePerUnit), 1, null);
    }

    private static CashAccount cash(Long id, String name, String balance, Currency currency) {
        CashAccount account = new CashAccount();
        account.setId(id);
        account.setName(name);
        account.setBalance(new BigDecimal(balance));
        account.setCurrency(currency);
        return account;
    }

    private static DepositAccount deposit(Long id, String name, String balance, String accruedInterest, Currency currency) {
        DepositAccount account = new DepositAccount();
        account.setId(id);
        account.setName(name);
        account.setBalance(new BigDecimal(balance));
        account.setAccruedInterest(new BigDecimal(accruedInterest));
        account.setCurrency(currency);
        return account;
    }

    private static GoldAccount gold(Long id, String name, String weight) {
        GoldAccount account = new GoldAccount(name, new BigDecimal(weight), Currency.UAH, PRICE_DATE.minusMonths(1));
        account.setId(id);
        return account;
    }

    private static SilverAccount silver(Long id, String name, String weight) {
        SilverAccount account = new SilverAccount(name, new BigDecimal(weight), Currency.UAH, PRICE_DATE.minusMonths(1));
        account.setId(id);
        return account;
    }

    private static FinancialGoal goal(String name, String targetAmount, Currency currency,
            LocalDate createdAt, LocalDate targetDate) {
        return new FinancialGoal(name, null, new BigDecimal(targetAmount), currency, createdAt, targetDate);
    }

    private static void attach(FinancialGoal goal, com.dnu.sfm.model.Account account, String percent) {
        goal.addAllocation(new GoalAccountAllocation(goal, account, new BigDecimal(percent), LocalDate.now()));
    }

    private static FinancialGoalFormDto form(String name, String amount, Currency currency, LocalDate targetDate,
            GoalAllocationRowDto... allocations) {
        FinancialGoalFormDto form = new FinancialGoalFormDto();
        form.setName(name);
        form.setDescription(null);
        form.setTargetAmountToday(new BigDecimal(amount));
        form.setCurrency(currency);
        form.setTargetDate(targetDate);
        form.setStatus(null);
        form.setAllocations(new ArrayList<>(List.of(allocations)));
        return form;
    }

    private static GoalAllocationRowDto alloc(long accountId, String percent) {
        return new GoalAllocationRowDto(accountId, null, null, null, new BigDecimal(percent));
    }

    /** Full-arity form fixture mirroring the record construction the store tests need. */
    private static FinancialGoalFormDto goalForm(String name, String description, BigDecimal amount,
            Currency currency, LocalDate targetDate, GoalStatus status,
            List<GoalAllocationRowDto> allocations) {
        FinancialGoalFormDto form = new FinancialGoalFormDto();
        form.setName(name);
        form.setDescription(description);
        form.setTargetAmountToday(amount);
        form.setCurrency(currency);
        form.setTargetDate(targetDate);
        form.setStatus(status);
        form.setAllocations(new ArrayList<>(allocations));
        return form;
    }

    /**
     * The service's exact growth factor: {@code (1+r)^years} with the base
     * kept as a {@code BigDecimal}, whole-number exponents via
     * {@link BigDecimal#pow(int, MathContext)} ({@link MathContext#DECIMAL64},
     * matching {@code DepositInterestCalculatorService}) and a fractional
     * remainder via the base's double value - mirrored from
     * {@code FinancialGoalServiceImpl#growthFactor}.
     */
    private static BigDecimal growth(double ratePercent, double years) {
        BigDecimal base = BigDecimal.ONE.add(
                BigDecimal.valueOf(ratePercent).divide(BigDecimal.valueOf(100), 10, RoundingMode.HALF_EVEN));
        if (years <= 0.0) {
            return BigDecimal.valueOf(Math.pow(base.doubleValue(), years)).setScale(10, RoundingMode.HALF_EVEN);
        }
        int wholeYears = (int) Math.floor(years);
        BigDecimal factor = base.pow(wholeYears, MathContext.DECIMAL64);
        double fraction = years - wholeYears;
        if (fraction > 0.0) {
            factor = factor.multiply(BigDecimal.valueOf(Math.pow(base.doubleValue(), fraction)));
        }
        return factor.setScale(10, RoundingMode.HALF_EVEN);
    }

    /** [raw, allocated] values of the named account's allocation row. */
    private static List<String> rowValues(GoalProgressDto dto, String accountName) {
        return dto.allocations().stream()
                .filter(row -> accountName.equals(row.accountName()))
                .findFirst()
                .map(row -> List.of(
                        row.rawAccountValueInGoalCurrency().toPlainString(),
                        row.allocatedValueInGoalCurrency().toPlainString()))
                .orElseThrow(() -> new AssertionError("No allocation row for " + accountName));
    }

    private static List<String> typeLabels(GoalProgressDto dto) {
        return dto.allocations().stream().map(com.dnu.sfm.dto.GoalAllocationDetailDto::accountType).toList();
    }

    private static List<String> statusLabels(GoalProgressDto dto) {
        return dto.allocations().stream()
                .map(row -> row.accountStatus().name())
                .toList();
    }
}
