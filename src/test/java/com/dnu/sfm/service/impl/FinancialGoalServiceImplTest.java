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
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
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
import static org.mockito.Mockito.never;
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
    @DisplayName("A 20-year goal projects its nominal target across the three inflation scenarios")
    void projectsNominalTargetAcrossScenarios() {
        LocalDate today = LocalDate.now();
        LocalDate targetDate = today.plusYears(20);
        FinancialGoal goal = goal("Retirement Fund", "1000000", Currency.UAH, today.minusYears(1), targetDate);
        when(goalRepository.findByIdWithAllocations(1L)).thenReturn(Optional.of(goal));
        when(inflationEstimateService.getInflationEstimate(Currency.UAH))
                .thenReturn(estimate(10.0, 6.0, 14.0));

        GoalProgressDto dto = service.getGoalProgress(1L);

        double n = ChronoUnit.DAYS.between(today, targetDate) / 365.0;
        assertThat(dto.inflationAvailable()).isTrue();
        assertThat(dto.remainingYears()).isCloseTo(n, within(1e-9));

        // No allocations: nothing saved yet, the full gap remains in today's money
        assertThat(dto.currentSavedToday()).isEqualByComparingTo("0.00");
        assertThat(dto.remainingGapToday()).isEqualByComparingTo("1000000.00");
        assertThat(dto.completionPercent()).isEqualByComparingTo("0.00");

        // Expected scenario: the sample mean of 10% p.a.
        assertThat(dto.expected().scenarioName()).isEqualTo("Expected");
        assertThat(dto.expected().annualInflationPercent()).isEqualTo(10.0);
        assertThat(dto.expected().futureNominalTarget())
                .isEqualByComparingTo(BigDecimal.valueOf(1_000_000).multiply(growth(10.0, n)).setScale(2, RoundingMode.HALF_UP));
        // Pessimistic = highest inflation (upper bound) inflates the target the most
        assertThat(dto.pessimistic().futureNominalTarget()).isGreaterThan(dto.expected().futureNominalTarget());
        assertThat(dto.optimistic().futureNominalTarget()).isLessThan(dto.expected().futureNominalTarget());
        // ... and erodes purchasing power the fastest
        assertThat(dto.pessimistic().purchasingPowerErosionPercent())
                .isGreaterThan(dto.expected().purchasingPowerErosionPercent());
        assertThat(dto.expected().purchasingPowerErosionPercent())
                .isGreaterThan(dto.optimistic().purchasingPowerErosionPercent());

        // Savings held without growth lose purchasing power: C_monthly x (1+r)^n for the final year
        assertThat(dto.requiredMonthlySavingsToday())
                .isEqualByComparingTo(BigDecimal.valueOf(1_000_000).divide(BigDecimal.valueOf(n * 12.0), 10, RoundingMode.HALF_EVEN).setScale(2, RoundingMode.HALF_UP));
        assertThat(dto.expected().finalYearMonthlyNominalContribution())
                .isEqualByComparingTo(BigDecimal.valueOf(1_000_000).divide(BigDecimal.valueOf(n * 12.0), 10, RoundingMode.HALF_EVEN)
                        .multiply(growth(10.0, n)).setScale(2, RoundingMode.HALF_UP));

        // Trajectory: one point per whole year, first point at today, monotonic nominal growth
        int lastOffset = (int) Math.ceil(n);
        assertThat(dto.trajectory()).hasSize(lastOffset + 1);
        GoalTrajectoryPointDto first = dto.trajectory().get(0);
        assertThat(first.yearOffset()).isZero();
        assertThat(first.calendarYear()).isEqualTo(today.getYear());
        assertThat(first.realTargetToday()).isEqualByComparingTo("1000000.00");
        assertThat(first.nominalTargetExpected()).isEqualByComparingTo("1000000.00");
        for (int t = 1; t <= lastOffset; t++) {
            GoalTrajectoryPointDto previous = dto.trajectory().get(t - 1);
            GoalTrajectoryPointDto current = dto.trajectory().get(t);
            assertThat(current.yearOffset()).isEqualTo(t);
            assertThat(current.nominalTargetExpected()).isGreaterThan(previous.nominalTargetExpected());
            assertThat(current.realTargetToday()).isEqualByComparingTo("1000000.00");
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
        // unallocated EUR account never enters the rows
        assertThat(dto.allocations()).noneMatch(row -> "EUR Wallet".equals(row.accountName()));
    }

    // ------------------------------------------------------------------
    // Scenario 3: gap and required savings
    // ------------------------------------------------------------------

    @Test
    @DisplayName("A fully funded foreign-currency goal shows zero gap, over-100% completion and zero required savings")
    void fullyFundedForeignCurrencyGoal() {
        LocalDate today = LocalDate.now();
        FinancialGoal goal = goal("Car", "10000", Currency.USD, today.minusYears(1), today.plusYears(3));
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
        assertThat(dto.remainingGapToday()).isEqualByComparingTo("0.00");
        assertThat(dto.completionPercent()).isEqualByComparingTo("105.00");
        assertThat(dto.requiredMonthlySavingsToday()).isEqualByComparingTo("0.00");
        assertThat(dto.requiredAnnualSavingsToday()).isEqualByComparingTo("0.00");
        // The nominal target still grows with inflation even when the gap is closed.
        double n = ChronoUnit.DAYS.between(today, today.plusYears(3)) / 365.0;
        assertThat(dto.expected().futureNominalTarget())
                .isEqualByComparingTo(BigDecimal.valueOf(10_000).multiply(growth(3.0, n)).setScale(2, RoundingMode.HALF_UP));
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
        // Annual requirement = gap / n
        assertThat(dto.requiredAnnualSavingsToday())
                .isEqualByComparingTo(BigDecimal.valueOf(37_500).divide(BigDecimal.valueOf(n), 10, RoundingMode.HALF_EVEN).setScale(2, RoundingMode.HALF_UP));
    }

    @Test
    @DisplayName("An overdue goal has a zero horizon: no annual requirement and a single trajectory point")
    void overdueGoalHasZeroHorizon() {
        LocalDate today = LocalDate.now();
        FinancialGoal goal = goal("Old Goal", "50000", Currency.UAH, today.minusYears(2), today.minusDays(1));
        attach(goal, cash(41L, "Savings", "10000", Currency.UAH), "100.0000");
        when(goalRepository.findByIdWithAllocations(5L)).thenReturn(Optional.of(goal));
        when(exchangeRateProviderService.getEffectiveRatesForDate(any())).thenReturn(Map.of());
        when(nbuMetalPriceService.getLatestPrices()).thenReturn(List.of());
        when(inflationEstimateService.getInflationEstimate(Currency.UAH)).thenReturn(estimate(8.0, 5.0, 11.0));

        GoalProgressDto dto = service.getGoalProgress(5L);

        assertThat(dto.remainingYears()).isZero();
        assertThat(dto.remainingGapToday()).isEqualByComparingTo("40000.00");
        assertThat(dto.completionPercent()).isEqualByComparingTo("20.00");
        assertThat(dto.requiredAnnualSavingsToday()).isNull(); // no time remains for a per-year plan
        assertThat(dto.requiredMonthlySavingsToday()).isEqualByComparingTo("40000.00"); // due immediately
        // (1+r)^0 = 1: nominal target equals the real target, erosion is zero, one trajectory point
        assertThat(dto.expected().futureNominalTarget()).isEqualByComparingTo("50000.00");
        assertThat(dto.expected().purchasingPowerErosionPercent()).isEqualByComparingTo("0.00");
        assertThat(dto.trajectory()).hasSize(1);
        assertThat(dto.trajectory().get(0).nominalTargetExpected()).isEqualByComparingTo("50000.00");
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

    /** The service's exact growth factor: (1+r)^years at the conversion scale. */
    private static BigDecimal growth(double ratePercent, double years) {
        return BigDecimal.valueOf(Math.pow(1.0 + ratePercent / 100.0, years))
                .setScale(10, RoundingMode.HALF_EVEN);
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
}
