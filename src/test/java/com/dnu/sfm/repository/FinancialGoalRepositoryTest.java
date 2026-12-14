package com.dnu.sfm.repository;

import com.dnu.sfm.model.AccountStatus;
import com.dnu.sfm.model.CashAccount;
import com.dnu.sfm.model.Currency;
import com.dnu.sfm.model.DepositAccount;
import com.dnu.sfm.model.FinancialGoal;
import com.dnu.sfm.model.GoalAccountAllocation;
import com.dnu.sfm.model.GoalStatus;
import com.dnu.sfm.model.GoldAccount;
import com.dnu.sfm.model.MetalType;
import org.hibernate.Hibernate;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;
import org.springframework.test.context.TestPropertySource;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Persistence tests for {@link FinancialGoal} and its
 * {@code GoalAccountAllocation} links: round-trips over the JOINED account
 * hierarchy, the derived finders, the fetch-join queries used under
 * {@code spring.jpa.open-in-view=false}, the cascade/orphanRemoval behaviour
 * and the optimistic-locking version column.
 * <p>
 * Runs against a dedicated SQLite file database (under {@code target/}, not
 * tracked by git), so the tests never touch the application's
 * {@code finance_app.db}; {@code Replace.NONE} keeps the real SQLite
 * DataSource instead of an embedded H2 substitute (SQLite is the dialect
 * this project ships with).
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:sqlite:target/financial-goals-repository-test.db",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.jpa.show-sql=false"
})
class FinancialGoalRepositoryTest {

    private static final LocalDate BASELINE = LocalDate.of(2026, 1, 1);
    private static final LocalDate TARGET_2046 = LocalDate.of(2046, 1, 1);

    @Autowired
    private TestEntityManager entityManager;

    @Autowired
    private FinancialGoalRepository goalRepository;

    @Autowired
    private GoalAccountAllocationRepository allocationRepository;

    @Autowired
    private AccountRepository accountRepository;

    private CashAccount cashAccount(String name, String balance, Currency currency) {
        CashAccount account = new CashAccount();
        account.setName(name);
        account.setBalance(new BigDecimal(balance));
        account.setCurrency(currency);
        account.setStatus(AccountStatus.ACTIVE);
        account.setStartDate(BASELINE);
        return account;
    }

    private DepositAccount depositAccount(String name, Currency currency) {
        return new DepositAccount(
                name,
                new BigDecimal("5000.0000"),
                currency,
                new BigDecimal("10.0000"),
                BigDecimal.ZERO,
                BASELINE,
                BASELINE.plusYears(2)
        );
    }

    private GoldAccount goldAccount(String name, Currency currency) {
        return new GoldAccount(name, new BigDecimal("25.500"), currency, BASELINE);
    }

    private FinancialGoal goal(String name, BigDecimal targetAmountToday, Currency currency,
                               LocalDate targetDate) {
        return new FinancialGoal(
                name,
                "Long-term savings goal",
                targetAmountToday,
                currency,
                BASELINE,
                targetDate
        );
    }

    @Test
    @DisplayName("Saving and reloading a goal with allocations to cash, deposit and gold accounts preserves everything")
    void saveAndReloadGoalWithAllocationsToAllAccountTypes() {
        CashAccount cash = cashAccount("Wallet", "350.0000", Currency.USD);
        DepositAccount deposit = depositAccount("Term Deposit USD", Currency.USD);
        GoldAccount gold = goldAccount("Gold Bars", Currency.USD);
        entityManager.persist(cash);
        entityManager.persist(deposit);
        entityManager.persist(gold);

        FinancialGoal goal = goal("Retirement Fund", new BigDecimal("500000.0000"), Currency.USD, TARGET_2046);
        goal.addAllocation(new GoalAccountAllocation(goal, cash, new BigDecimal("50"), BASELINE));
        goal.addAllocation(new GoalAccountAllocation(goal, deposit, new BigDecimal("30.5"), BASELINE));
        goal.addAllocation(new GoalAccountAllocation(goal, gold, new BigDecimal("19.5"), BASELINE));
        FinancialGoal saved = entityManager.persistAndFlush(goal);
        entityManager.clear();

        Optional<FinancialGoal> reloaded = goalRepository.findByIdWithAllocations(saved.getId());

        assertThat(reloaded).isPresent();
        FinancialGoal loaded = reloaded.get();
        assertThat(loaded.getName()).isEqualTo("Retirement Fund");
        assertThat(loaded.getDescription()).isEqualTo("Long-term savings goal");
        assertThat(loaded.getTargetAmountToday()).isEqualByComparingTo("500000.0000");
        assertThat(loaded.getCurrency()).isEqualTo(Currency.USD);
        assertThat(loaded.getCreatedAt()).isEqualTo(BASELINE);
        assertThat(loaded.getTargetDate()).isEqualTo(TARGET_2046);
        assertThat(loaded.getStatus()).isEqualTo(GoalStatus.ACTIVE);
        assertThat(loaded.getVersion()).isNotNull().isEqualTo(0L);

        assertThat(loaded.getAllocations()).hasSize(3);
        assertThat(loaded.getAllocations())
                .extracting(GoalAccountAllocation::getAccount)
                .satisfies(accounts -> assertThat(accounts.get(0)).isInstanceOf(CashAccount.class))
                .satisfies(accounts -> assertThat(accounts.get(1)).isInstanceOf(DepositAccount.class))
                .satisfies(accounts -> assertThat(accounts.get(2)).isInstanceOf(GoldAccount.class));
        assertThat(loaded.getAllocations())
                .extracting(GoalAccountAllocation::getAllocationPercent)
                .usingElementComparator(BigDecimal::compareTo)
                .containsExactly(
                        new BigDecimal("50.0000"),
                        new BigDecimal("30.5000"),
                        new BigDecimal("19.5000"));
        assertThat(loaded.getAllocations())
                .allSatisfy(allocation -> {
                    assertThat(allocation.getGoal().getId()).isEqualTo(saved.getId());
                    assertThat(allocation.getAssignedAt()).isEqualTo(BASELINE);
                    assertThat(allocation.getId()).isNotNull();
                });

        CashAccount reloadedCash = (CashAccount) loaded.getAllocations().get(0).getAccount();
        assertThat(reloadedCash.getBalance()).isEqualByComparingTo("350.0000");
        assertThat(reloadedCash.getStatus()).isEqualTo(AccountStatus.ACTIVE);

        GoldAccount reloadedGold = (GoldAccount) loaded.getAllocations().get(2).getAccount();
        assertThat(reloadedGold.getTotalWeightGrams()).isEqualByComparingTo("25.500");
        assertThat(reloadedGold.getMetalType()).isEqualTo(MetalType.GOLD);
    }

    @Test
    @DisplayName("Derived finders order by target date and filter by status and currency")
    void derivedFindersOrderByTargetDateAndFilterStatusAndCurrency() {
        entityManager.persist(cashAccount("Wallet", "100.0000", Currency.USD));

        FinancialGoal early = goal("Car Upgrade", new BigDecimal("15000.0000"), Currency.USD,
                LocalDate.of(2030, 6, 1));
        FinancialGoal later = goal("Apartment Purchase", new BigDecimal("900000.0000"), Currency.UAH,
                LocalDate.of(2046, 3, 15));
        FinancialGoal paused = goal("Boat", new BigDecimal("40000.0000"), Currency.USD,
                LocalDate.of(2040, 1, 1));
        paused.setStatus(GoalStatus.PAUSED);
        entityManager.persist(early);
        entityManager.persist(later);
        entityManager.persist(paused);
        entityManager.flush();
        entityManager.clear();

        List<FinancialGoal> all = goalRepository.findAllByOrderByTargetDateAsc();
        assertThat(all)
                .extracting(FinancialGoal::getName)
                .containsExactly("Car Upgrade", "Boat", "Apartment Purchase");

        List<FinancialGoal> active = goalRepository.findByStatusOrderByTargetDateAsc(GoalStatus.ACTIVE);
        assertThat(active)
                .extracting(FinancialGoal::getName)
                .containsExactly("Car Upgrade", "Apartment Purchase");

        List<FinancialGoal> activeUsd = goalRepository.findByCurrencyAndStatusOrderByTargetDateAsc(
                Currency.USD, GoalStatus.ACTIVE);
        assertThat(activeUsd)
                .extracting(FinancialGoal::getName)
                .containsExactly("Car Upgrade");

        List<FinancialGoal> activeUah = goalRepository.findByCurrencyAndStatusOrderByTargetDateAsc(
                Currency.UAH, GoalStatus.ACTIVE);
        assertThat(activeUah)
                .extracting(FinancialGoal::getName)
                .containsExactly("Apartment Purchase");
    }

    @Test
    @DisplayName("findAllWithAllocations fetches allocations and their accounts eagerly in one query")
    void findAllWithAllocationsFetchesAllocationsAndAccountsEagerly() {
        CashAccount cash = cashAccount("Emergency Cash", "1200.0000", Currency.EUR);
        GoldAccount gold = goldAccount("Gold Stash", Currency.EUR);
        entityManager.persist(cash);
        entityManager.persist(gold);

        FinancialGoal first = goal("House Down Payment", new BigDecimal("60000.0000"), Currency.EUR,
                LocalDate.of(2035, 9, 1));
        first.addAllocation(new GoalAccountAllocation(first, cash, new BigDecimal("70"), BASELINE));

        FinancialGoal second = goal("Children Education", new BigDecimal("25000.0000"), Currency.EUR,
                LocalDate.of(2042, 1, 1));
        second.addAllocation(new GoalAccountAllocation(second, gold, new BigDecimal("100"), BASELINE));

        entityManager.persist(first);
        entityManager.persist(second);
        entityManager.flush();
        entityManager.clear();

        List<FinancialGoal> goals = goalRepository.findAllWithAllocations();

        assertThat(goals).hasSize(2);
        assertThat(goals)
                .extracting(FinancialGoal::getName)
                .containsExactly("House Down Payment", "Children Education");

        for (FinancialGoal loaded : goals) {
            assertThat(Hibernate.isInitialized(loaded.getAllocations())).isTrue();
            for (GoalAccountAllocation allocation : loaded.getAllocations()) {
                assertThat(Hibernate.isInitialized(allocation.getAccount())).isTrue();
                assertThat(allocation.getAccount().getId()).isNotNull();
                assertThat(allocation.getAccount().getName()).isNotBlank();
            }
        }

        FinancialGoal house = goals.get(0);
        assertThat(house.getAllocations()).hasSize(1);
        assertThat(house.getAllocations().get(0).getAccount()).isInstanceOf(CashAccount.class);
        assertThat(house.getAllocations().get(0).getAccount().getName()).isEqualTo("Emergency Cash");

        FinancialGoal education = goals.get(1);
        assertThat(education.getAllocations()).hasSize(1);
        assertThat(education.getAllocations().get(0).getAccount()).isInstanceOf(GoldAccount.class);
        assertThat(education.getAllocations().get(0).getAccount().getName()).isEqualTo("Gold Stash");
    }

    @Test
    @DisplayName("findByIdWithAllocations scopes allocations to the requested goal and returns empty for an unknown id")
    void findByIdWithAllocationsScopesAllocationsToTheRequestedGoal() {
        CashAccount cash = cashAccount("Shared Wallet", "900.0000", Currency.UAH);
        entityManager.persist(cash);

        FinancialGoal first = goal("First Goal", new BigDecimal("10000.0000"), Currency.UAH,
                LocalDate.of(2036, 1, 1));
        first.addAllocation(new GoalAccountAllocation(first, cash, new BigDecimal("60"), BASELINE));
        FinancialGoal second = goal("Second Goal", new BigDecimal("20000.0000"), Currency.UAH,
                LocalDate.of(2037, 1, 1));
        second.addAllocation(new GoalAccountAllocation(second, cash, new BigDecimal("40"), BASELINE));
        entityManager.persist(first);
        entityManager.persist(second);
        entityManager.flush();
        entityManager.clear();

        Optional<FinancialGoal> loaded = goalRepository.findByIdWithAllocations(first.getId());
        assertThat(loaded).isPresent();
        assertThat(loaded.get().getName()).isEqualTo("First Goal");
        assertThat(loaded.get().getAllocations()).hasSize(1);
        assertThat(loaded.get().getAllocations().get(0).getGoal().getId()).isEqualTo(first.getId());
        assertThat(loaded.get().getAllocations().get(0).getAllocationPercent())
                .isEqualByComparingTo("60.0000");

        assertThat(goalRepository.findByIdWithAllocations(999_999L)).isEmpty();
    }

    @Test
    @DisplayName("Removing an allocation from the goal deletes the orphan row on flush (orphanRemoval)")
    void removingAllocationFromGoalDeletesOrphanRow() {
        CashAccount cash = cashAccount("Savings Jar", "300.0000", Currency.USD);
        entityManager.persist(cash);
        FinancialGoal goal = goal("New Laptop", new BigDecimal("2000.0000"), Currency.USD,
                LocalDate.of(2028, 5, 1));
        goal.addAllocation(new GoalAccountAllocation(goal, cash, new BigDecimal("100"), BASELINE));
        entityManager.persistAndFlush(goal);
        entityManager.clear();

        FinancialGoal loaded = goalRepository.findByIdWithAllocations(goal.getId()).orElseThrow();
        GoalAccountAllocation allocation = loaded.getAllocations().get(0);
        loaded.removeAllocation(allocation);
        entityManager.persistAndFlush(loaded);
        entityManager.clear();

        assertThat(allocationRepository.findByGoalId(goal.getId())).isEmpty();
        assertThat(goalRepository.findById(goal.getId())).isPresent();
        assertThat(accountRepository.findById(cash.getId())).isPresent();
    }

    @Test
    @DisplayName("The optimistic-locking version increments on each flushed update")
    void versionIncrementsOnUpdate() {
        FinancialGoal goal = goal("Summer House", new BigDecimal("80000.0000"), Currency.EUR,
                LocalDate.of(2045, 7, 1));
        entityManager.persistAndFlush(goal);
        entityManager.clear();

        FinancialGoal loaded = goalRepository.findById(goal.getId()).orElseThrow();
        assertThat(loaded.getVersion()).isEqualTo(0L);
        loaded.setDescription("Updated description");
        entityManager.persistAndFlush(loaded);
        entityManager.clear();

        FinancialGoal reloaded = goalRepository.findById(goal.getId()).orElseThrow();
        assertThat(reloaded.getVersion()).isEqualTo(1L);
        assertThat(reloaded.getDescription()).isEqualTo("Updated description");
    }
}
