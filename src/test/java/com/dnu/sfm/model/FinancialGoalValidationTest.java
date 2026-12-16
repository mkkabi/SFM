package com.dnu.sfm.model;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Domain validation tests for {@link FinancialGoal} and
 * {@link GoalAccountAllocation} constructors: a goal can only be created with
 * a non-blank name, a strictly positive target amount, a currency and a
 * target date after the baseline date; an allocation can only be created
 * with a positive share of at most 100%.
 */
class FinancialGoalValidationTest {

    private static final LocalDate BASELINE = LocalDate.of(2026, 1, 1);
    private static final LocalDate TARGET = LocalDate.of(2046, 1, 1);

    private FinancialGoal goal(String name, BigDecimal targetAmountToday, Currency currency,
                               LocalDate createdAt, LocalDate targetDate) {
        return new FinancialGoal(name, null, targetAmountToday, currency, createdAt, targetDate);
    }

    private CashAccount cashAccount() {
        CashAccount account = new CashAccount();
        account.setName("Wallet");
        account.setStartDate(BASELINE);
        return account;
    }

    @Test
    @DisplayName("A valid goal is created as ACTIVE and keeps all given values")
    void validGoalIsCreatedActive() {
        FinancialGoal goal = goal("Retirement Fund", new BigDecimal("500000"), Currency.UAH,
                BASELINE, TARGET);

        assertThat(goal.getName()).isEqualTo("Retirement Fund");
        assertThat(goal.getTargetAmountToday()).isEqualByComparingTo("500000");
        assertThat(goal.getCurrency()).isEqualTo(Currency.UAH);
        assertThat(goal.getCreatedAt()).isEqualTo(BASELINE);
        assertThat(goal.getTargetDate()).isEqualTo(TARGET);
        assertThat(goal.getStatus()).isEqualTo(GoalStatus.ACTIVE);
        assertThat(goal.getAllocations()).isEmpty();
    }

    @Test
    @DisplayName("Blank, empty or missing goal names are rejected")
    void blankNameIsRejected() {
        assertThatThrownBy(() -> goal(null, new BigDecimal("1000"), Currency.USD, BASELINE, TARGET))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("name");
        assertThatThrownBy(() -> goal("   ", new BigDecimal("1000"), Currency.USD, BASELINE, TARGET))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("name");
        assertThatThrownBy(() -> goal("", new BigDecimal("1000"), Currency.USD, BASELINE, TARGET))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("name");
    }

    @Test
    @DisplayName("Zero, negative or missing target amounts are rejected")
    void nonPositiveTargetAmountIsRejected() {
        assertThatThrownBy(() -> goal("Goal", null, Currency.USD, BASELINE, TARGET))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Target amount");
        assertThatThrownBy(() -> goal("Goal", BigDecimal.ZERO, Currency.USD, BASELINE, TARGET))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Target amount");
        assertThatThrownBy(() -> goal("Goal", new BigDecimal("-10.0000"), Currency.USD, BASELINE, TARGET))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Target amount");
    }

    @Test
    @DisplayName("A missing currency is rejected")
    void missingCurrencyIsRejected() {
        assertThatThrownBy(() -> goal("Goal", new BigDecimal("1000"), null, BASELINE, TARGET))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("currency");
    }

    @Test
    @DisplayName("The target date must be strictly after the baseline date")
    void targetDateNotAfterBaselineIsRejected() {
        assertThatThrownBy(() -> goal("Goal", new BigDecimal("1000"), Currency.USD, BASELINE, BASELINE))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Target date");
        assertThatThrownBy(() -> goal("Goal", new BigDecimal("1000"), Currency.USD, TARGET, BASELINE))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Target date");
        assertThatThrownBy(() -> goal("Goal", new BigDecimal("1000"), Currency.USD, BASELINE, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Target date");
        assertThatThrownBy(() -> goal("Goal", new BigDecimal("1000"), Currency.USD, null, TARGET))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("baseline");
    }

    @Test
    @DisplayName("A target date one day after the baseline is accepted (boundary)")
    void targetDateOneDayAfterBaselineIsAccepted() {
        assertThatCode(() -> goal("Goal", new BigDecimal("1000"), Currency.USD,
                BASELINE, BASELINE.plusDays(1)))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("A valid allocation keeps goal, account, share and assignment date")
    void validAllocationKeepsValues() {
        FinancialGoal goal = goal("Goal", new BigDecimal("1000"), Currency.USD, BASELINE, TARGET);
        CashAccount account = cashAccount();

        GoalAccountAllocation allocation =
                new GoalAccountAllocation(goal, account, new BigDecimal("60"), BASELINE);

        assertThat(allocation.getGoal()).isSameAs(goal);
        assertThat(allocation.getAccount()).isSameAs(account);
        assertThat(allocation.getAllocationPercent()).isEqualByComparingTo("60.0000");
        assertThat(allocation.getAssignedAt()).isEqualTo(BASELINE);
    }

    @Test
    @DisplayName("Allocation shares of 100% and fractions of a percent are accepted (boundaries)")
    void allocationPercentBoundariesAreAccepted() {
        FinancialGoal goal = goal("Goal", new BigDecimal("1000"), Currency.USD, BASELINE, TARGET);
        CashAccount account = cashAccount();

        assertThatCode(() -> new GoalAccountAllocation(goal, account,
                new BigDecimal("100"), BASELINE)).doesNotThrowAnyException();
        assertThatCode(() -> new GoalAccountAllocation(goal, account,
                new BigDecimal("0.0001"), BASELINE)).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("Allocation shares that are zero, negative, above 100% or missing are rejected")
    void invalidAllocationPercentIsRejected() {
        FinancialGoal goal = goal("Goal", new BigDecimal("1000"), Currency.USD, BASELINE, TARGET);
        CashAccount account = cashAccount();

        assertThatThrownBy(() -> new GoalAccountAllocation(goal, account, null, BASELINE))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("strictly positive");
        assertThatThrownBy(() -> new GoalAccountAllocation(goal, account, BigDecimal.ZERO, BASELINE))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("strictly positive");
        assertThatThrownBy(() -> new GoalAccountAllocation(goal, account, new BigDecimal("-5"), BASELINE))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("strictly positive");
        assertThatThrownBy(() -> new GoalAccountAllocation(goal, account, new BigDecimal("100.0001"), BASELINE))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("exceed 100");
    }

    @Test
    @DisplayName("Allocations without a goal, account or assignment date are rejected")
    void allocationReferencesAreValidated() {
        FinancialGoal goal = goal("Goal", new BigDecimal("1000"), Currency.USD, BASELINE, TARGET);
        CashAccount account = cashAccount();

        assertThatThrownBy(() -> new GoalAccountAllocation(null, account, new BigDecimal("50"), BASELINE))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("goal");
        assertThatThrownBy(() -> new GoalAccountAllocation(goal, null, new BigDecimal("50"), BASELINE))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("account");
        assertThatThrownBy(() -> new GoalAccountAllocation(goal, account, new BigDecimal("50"), null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("date");
    }

    @Test
    @DisplayName("addAllocation links both sides of the relationship; removeAllocation unlinks and reports")
    void allocationHelpersKeepBothSidesInSync() {
        FinancialGoal goal = goal("Goal", new BigDecimal("1000"), Currency.USD, BASELINE, TARGET);
        CashAccount account = cashAccount();

        GoalAccountAllocation allocation = new GoalAccountAllocation();
        allocation.setAccount(account);
        allocation.setAllocationPercent(new BigDecimal("50.0000"));
        allocation.setAssignedAt(BASELINE);
        goal.addAllocation(allocation);

        assertThat(allocation.getGoal()).isSameAs(goal);
        assertThat(goal.getAllocations()).containsExactly(allocation);

        assertThat(goal.removeAllocation(allocation)).isTrue();
        assertThat(allocation.getGoal()).isNull();
        assertThat(goal.getAllocations()).isEmpty();

        assertThat(goal.removeAllocation(allocation)).isFalse();
    }
}
