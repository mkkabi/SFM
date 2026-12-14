package com.dnu.sfm.repository;

import com.dnu.sfm.model.AccountStatus;
import com.dnu.sfm.model.CashAccount;
import com.dnu.sfm.model.Currency;
import com.dnu.sfm.model.DepositAccount;
import com.dnu.sfm.model.FinancialGoal;
import com.dnu.sfm.model.GoalAccountAllocation;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;
import org.springframework.test.context.TestPropertySource;

import java.math.BigDecimal;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Persistence tests for {@link GoalAccountAllocation}: the
 * (goal_id, account_id) uniqueness constraint, the allocation lookups by
 * goal and by account, and the {@code sumAllocationPercentByAccountId}
 * invariant checker used by the service layer to keep the combined shares of
 * one account at or below 100.0000%.
 * <p>
 * Uses the same dedicated SQLite test database as
 * {@code FinancialGoalRepositoryTest}, so both classes share one warmed-up
 * Spring context (the transaction of each test rolls back afterwards).
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:sqlite:target/financial-goals-repository-test.db",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.jpa.show-sql=false"
})
class GoalAccountAllocationRepositoryTest {

    private static final LocalDate BASELINE = LocalDate.of(2026, 1, 1);

    @Autowired
    private TestEntityManager entityManager;

    @Autowired
    private GoalAccountAllocationRepository allocationRepository;

    private CashAccount cashAccount(String name, Currency currency) {
        CashAccount account = new CashAccount();
        account.setName(name);
        account.setBalance(new BigDecimal("1000.0000"));
        account.setCurrency(currency);
        account.setStatus(AccountStatus.ACTIVE);
        account.setStartDate(BASELINE);
        return account;
    }

    private DepositAccount depositAccount(String name, Currency currency) {
        return new DepositAccount(
                name,
                new BigDecimal("8000.0000"),
                currency,
                new BigDecimal("8.0000"),
                BigDecimal.ZERO,
                BASELINE,
                BASELINE.plusYears(3)
        );
    }

    private FinancialGoal goal(String name, Currency currency, LocalDate targetDate) {
        return new FinancialGoal(
                name,
                null,
                new BigDecimal("100000.0000"),
                currency,
                BASELINE,
                targetDate
        );
    }

    @Test
    @DisplayName("A second allocation for the same (goal, account) pair is rejected by the unique constraint")
    void duplicateGoalAccountPairIsRejectedByUniqueConstraint() {
        // The SQLite community dialect's schema exporter silently skips
        // @UniqueConstraint (SQLite has no ALTER TABLE ADD CONSTRAINT), so
        // the rule declared as uk_goal_account_allocation on the entity is
        // applied here as the equivalent unique index - exactly the statement
        // a SQLite-tailored exporter would emit. The transactional test rolls
        // the index back together with the data.
        entityManager.getEntityManager()
                .createNativeQuery("CREATE UNIQUE INDEX ux_goal_account_allocation_test "
                        + "ON goal_account_allocations (goal_id, account_id)")
                .executeUpdate();

        CashAccount cash = cashAccount("Shared Cash", Currency.USD);
        entityManager.persist(cash);
        FinancialGoal goal = goal("Car Purchase", Currency.USD, LocalDate.of(2032, 1, 1));
        entityManager.persist(goal);

        allocationRepository.saveAndFlush(new GoalAccountAllocation(goal, cash, new BigDecimal("60"), BASELINE));

        GoalAccountAllocation duplicate = new GoalAccountAllocation(goal, cash, new BigDecimal("40"), BASELINE);
        // SQLite reports no SQLState for constraint violations, so Hibernate
        // cannot classify the failure and Spring wraps it as JpaSystemException
        // instead of DataIntegrityViolationException - what matters is the
        // SQLITE_CONSTRAINT_UNIQUE rejection of the duplicate pair.
        assertThatThrownBy(() -> allocationRepository.saveAndFlush(duplicate))
                .isInstanceOf(RuntimeException.class)
                .hasRootCauseInstanceOf(SQLException.class)
                .hasStackTraceContaining("UNIQUE constraint failed");

        // A raw count avoids re-flushing the failed insert; exactly the first
        // allocation must have survived.
        entityManager.clear();
        Number rows = (Number) entityManager.getEntityManager()
                .createNativeQuery("SELECT COUNT(*) FROM goal_account_allocations "
                        + "WHERE goal_id = ?1 AND account_id = ?2")
                .setParameter(1, goal.getId())
                .setParameter(2, cash.getId())
                .getSingleResult();
        assertThat(rows.longValue()).isEqualTo(1L);
    }

    @Test
    @DisplayName("sumAllocationPercentByAccountId sums the shares of one account across multiple goals")
    void sumAllocationPercentSumsSharesAcrossGoals() {
        CashAccount cash = cashAccount("Split Cash", Currency.UAH);
        DepositAccount deposit = depositAccount("Dedicated Deposit", Currency.UAH);
        entityManager.persist(cash);
        entityManager.persist(deposit);

        FinancialGoal first = goal("Retirement Fund", Currency.UAH, LocalDate.of(2046, 1, 1));
        FinancialGoal second = goal("Apartment Purchase", Currency.UAH, LocalDate.of(2038, 1, 1));
        FinancialGoal third = goal("Children Education", Currency.UAH, LocalDate.of(2040, 9, 1));
        entityManager.persist(first);
        entityManager.persist(second);
        entityManager.persist(third);

        // cash is split across three goals: 60% + 25.5% + 14.5% = 100%
        allocationRepository.saveAndFlush(new GoalAccountAllocation(first, cash, new BigDecimal("60"), BASELINE));
        allocationRepository.saveAndFlush(new GoalAccountAllocation(second, cash, new BigDecimal("25.5"), BASELINE));
        allocationRepository.saveAndFlush(new GoalAccountAllocation(third, cash, new BigDecimal("14.5"), BASELINE));
        // deposit is fully dedicated to one goal
        allocationRepository.saveAndFlush(new GoalAccountAllocation(first, deposit, new BigDecimal("100"), BASELINE));
        entityManager.clear();

        BigDecimal cashSum = allocationRepository.sumAllocationPercentByAccountId(cash.getId());
        assertThat(cashSum).isNotNull().isEqualByComparingTo("100.0000");

        BigDecimal depositSum = allocationRepository.sumAllocationPercentByAccountId(deposit.getId());
        assertThat(depositSum).isNotNull().isEqualByComparingTo("100.0000");
    }

    @Test
    @DisplayName("An account without any allocations sums to 0, not null")
    void sumAllocationPercentReturnsZeroForUnassignedAccount() {
        CashAccount untouched = cashAccount("Unassigned Cash", Currency.USD);
        entityManager.persist(untouched);
        entityManager.flush();
        entityManager.clear();

        BigDecimal sum = allocationRepository.sumAllocationPercentByAccountId(untouched.getId());
        assertThat(sum).isNotNull().isEqualByComparingTo("0");
    }

    @Test
    @DisplayName("findByGoalId and findByAccountId return only the matching rows")
    void lookupsByGoalAndByAccountScopeCorrectly() {
        CashAccount cash = cashAccount("Cash A", Currency.EUR);
        DepositAccount deposit = depositAccount("Deposit B", Currency.EUR);
        entityManager.persist(cash);
        entityManager.persist(deposit);

        FinancialGoal first = goal("Goal One", Currency.EUR, LocalDate.of(2033, 1, 1));
        FinancialGoal second = goal("Goal Two", Currency.EUR, LocalDate.of(2034, 1, 1));
        entityManager.persist(first);
        entityManager.persist(second);

        GoalAccountAllocation cashToFirst = new GoalAccountAllocation(first, cash, new BigDecimal("30"), BASELINE);
        GoalAccountAllocation cashToSecond = new GoalAccountAllocation(second, cash, new BigDecimal("20"), BASELINE);
        GoalAccountAllocation depositToFirst = new GoalAccountAllocation(first, deposit, new BigDecimal("100"), BASELINE);
        allocationRepository.saveAllAndFlush(List.of(cashToFirst, cashToSecond, depositToFirst));
        entityManager.clear();

        assertThat(allocationRepository.findByGoalId(first.getId()))
                .hasSize(2)
                .extracting(GoalAccountAllocation::getId)
                .containsExactlyInAnyOrder(cashToFirst.getId(), depositToFirst.getId());

        assertThat(allocationRepository.findByAccountId(cash.getId()))
                .hasSize(2)
                .extracting(GoalAccountAllocation::getId)
                .containsExactlyInAnyOrder(cashToFirst.getId(), cashToSecond.getId());

        Optional<GoalAccountAllocation> exact = allocationRepository
                .findByGoalIdAndAccountId(second.getId(), cash.getId());
        assertThat(exact).isPresent();
        assertThat(exact.get().getAllocationPercent()).isEqualByComparingTo("20.0000");

        assertThat(allocationRepository.findByGoalIdAndAccountId(second.getId(), deposit.getId())).isEmpty();
    }
}
