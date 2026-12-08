package com.dnu.sfm.service.impl;

import com.dnu.sfm.dto.BalanceHistoryDto;
import com.dnu.sfm.dto.BalanceHistoryDto.BalanceStepDto;
import com.dnu.sfm.model.CashAccount;
import com.dnu.sfm.model.Currency;
import com.dnu.sfm.model.DepositAccount;
import com.dnu.sfm.model.GoldAccount;
import com.dnu.sfm.model.MetalTransaction;
import com.dnu.sfm.model.MetalTransactionType;
import com.dnu.sfm.model.MetalType;
import com.dnu.sfm.model.SilverAccount;
import com.dnu.sfm.model.Transaction;
import com.dnu.sfm.model.TransactionType;
import com.dnu.sfm.repository.MetalTransactionRepository;
import com.dnu.sfm.repository.TransactionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

/**
 * Unit tests for the per-currency balance history behind the home page chart.
 * <p>
 * The chart must plot a step function of the TOTAL holdings in each currency,
 * shaped ONLY by transactions that move money into or out of the user's
 * pockets: deposits (+), withdrawals (-) and credited deposit interest (+).
 * Transfer legs between own accounts (DEBIT/CREDIT, incl. the deposit-close
 * payout) must not appear, and every step must carry the transaction date.
 */
@ExtendWith(MockitoExtension.class)
class BalanceHistoryServiceImplTest {

    @Mock
    private TransactionRepository transactionRepository;

    @Mock
    private MetalTransactionRepository metalTransactionRepository;

    @InjectMocks
    private BalanceHistoryServiceImpl service;

    private CashAccount wallet;
    private DepositAccount deposit;

    @BeforeEach
    void setUp() {
        wallet = new CashAccount();
        wallet.setId(1L);
        wallet.setName("Wallet");
        wallet.setCurrency(Currency.UAH);

        deposit = new DepositAccount("Term Deposit",
                new BigDecimal("1000.00"), Currency.UAH,
                new BigDecimal("13.5000"), new BigDecimal("5.0000"),
                LocalDate.of(2025, 11, 30), LocalDate.of(2026, 11, 30));
        deposit.setId(2L);
    }

    /** Builds a ledger row as it would be persisted by TransactionServiceImp. */
    private static Transaction tx(com.dnu.sfm.model.Account account, TransactionType type,
                                  String amount, LocalDateTime timestamp) {
        return new Transaction(account, type, new BigDecimal(amount), account.getCurrency(),
                new BigDecimal("100.00"), new BigDecimal("100.00"),
                new BigDecimal("24.39"), new BigDecimal("22.22"),
                new BigDecimal("41.0000"), new BigDecimal("45.0000"), timestamp);
    }

    @Test
    @DisplayName("Steps reflect deposits, withdrawals and credited interest on their dates; transfers are ignored")
    void buildsStepFunctionFromDepositsWithdrawalsAndInterestOnly() {
        // Ledger of the close scenario: wallet top-up, deposit principal, the
        // payout transfer legs (must be ignored) and the credited interest
        LocalDateTime depositDay = LocalDateTime.of(2025, 11, 30, 0, 0);
        LocalDateTime walletDay = LocalDateTime.of(2026, 11, 30, 9, 0);
        LocalDateTime closeDay = LocalDateTime.of(2026, 12, 1, 19, 31);

        List<Transaction> ledger = List.of(
                // deposit account: principal, then close-time interest + payout legs
                tx(deposit, TransactionType.DEPOSIT, "1000.00", depositDay),
                tx(deposit, TransactionType.INTEREST, "128.25", closeDay),
                tx(deposit, TransactionType.DEBIT, "1128.25", closeDay),            // payout leg - excluded
                // wallet: initial cash, incoming payout leg (excluded)
                tx(wallet, TransactionType.DEPOSIT, "100.00", walletDay),
                tx(wallet, TransactionType.CREDIT, "1128.25", closeDay.plusSeconds(1)), // payout leg - excluded
                // a pure transfer between cash accounts - excluded
                tx(wallet, TransactionType.CREDIT, "500.00", LocalDateTime.of(2026, 12, 2, 12, 0)));

        // repository returns rows in arbitrary order - the service must sort
        when(transactionRepository.findAll()).thenReturn(ledger);

        BalanceHistoryDto dto = service.getBalanceHistory();

        // Only currencies with at least one balance-changing transaction are listed
        assertThat(dto.currencies()).containsExactly("UAH");

        List<BalanceStepDto> steps = dto.stepsByCurrency().get("UAH");
        assertThat(steps).hasSize(3);

        // Steps in chronological order, each on the transaction's date, with the
        // cumulative total after the transaction (transfers never change it)
        assertThat(steps.get(0).date()).isEqualTo(LocalDate.of(2025, 11, 30));
        assertThat(steps.get(0).balanceAfter()).isEqualByComparingTo("1000.00");

        assertThat(steps.get(1).date()).isEqualTo(LocalDate.of(2026, 11, 30));
        assertThat(steps.get(1).balanceAfter()).isEqualByComparingTo("1100.00");

        // The interest credit is the only movement at close: 1100 + 128.25.
        // The DEBIT/CREDIT payout legs leave the total untouched.
        assertThat(steps.get(2).date()).isEqualTo(LocalDate.of(2026, 12, 1));
        assertThat(steps.get(2).balanceAfter()).isEqualByComparingTo("1228.25");
    }

    @Test
    @DisplayName("Withdrawals are negative steps and currencies are reported in enum order")
    void withdrawalsAreNegativeStepsAndCurrenciesKeepEnumOrder() {
        CashAccount usdWallet = new CashAccount();
        usdWallet.setId(3L);
        usdWallet.setName("USD Wallet");
        usdWallet.setCurrency(Currency.USD);

        when(transactionRepository.findAll()).thenReturn(List.of(
                tx(usdWallet, TransactionType.DEPOSIT, "200.00", LocalDateTime.of(2026, 1, 5, 10, 0)),
                tx(usdWallet, TransactionType.WITHDRAWAL, "50.00", LocalDateTime.of(2026, 6, 1, 10, 0)),
                tx(wallet, TransactionType.DEPOSIT, "700.00", LocalDateTime.of(2026, 3, 1, 10, 0))));

        BalanceHistoryDto dto = service.getBalanceHistory();

        assertThat(dto.currencies()).containsExactly("USD", "UAH"); // Currency.values() order

        List<BalanceStepDto> usd = dto.stepsByCurrency().get("USD");
        assertThat(usd).hasSize(2);
        assertThat(usd.get(0).date()).isEqualTo(LocalDate.of(2026, 1, 5));
        assertThat(usd.get(0).balanceAfter()).isEqualByComparingTo("200.00");
        assertThat(usd.get(1).date()).isEqualTo(LocalDate.of(2026, 6, 1));
        assertThat(usd.get(1).balanceAfter()).isEqualByComparingTo("150.00");

        assertThat(dto.stepsByCurrency().get("UAH")).hasSize(1);
        assertThat(dto.stepsByCurrency().get("UAH").get(0).balanceAfter()).isEqualByComparingTo("700.00");
    }

    @Test
    @DisplayName("No balance-changing transactions: empty currency list and empty series")
    void emptyLedgerYieldsEmptyHistory() {
        // Only transfer legs: no currency qualifies
        when(transactionRepository.findAll()).thenReturn(List.of(
                tx(wallet, TransactionType.DEBIT, "300.00", LocalDateTime.of(2026, 2, 1, 10, 0))));

        BalanceHistoryDto dto = service.getBalanceHistory();

        assertThat(dto.currencies()).isEmpty();
        assertThat(dto.stepsByCurrency()).isEmpty();
    }

    @Test
    @DisplayName("Metal movements build gram-based XAU/XAG series after the fiat currencies")
    void metalMovementsBuildGramSeriesAfterFiatCurrencies() {
        GoldAccount bullion = new GoldAccount("Gold Bullion", new BigDecimal("30.000"),
                Currency.USD, LocalDate.of(2026, 1, 1));
        bullion.setId(10L);
        GoldAccount coins = new GoldAccount("Gold Coins", new BigDecimal("20.000"),
                Currency.USD, LocalDate.of(2026, 1, 12));
        coins.setId(11L);
        SilverAccount silver = new SilverAccount("Silver Collection", new BigDecimal("500.000"),
                Currency.USD, LocalDate.of(2026, 1, 20));
        silver.setId(12L);

        when(transactionRepository.findAll()).thenReturn(List.of(
                tx(wallet, TransactionType.DEPOSIT, "700.00", LocalDateTime.of(2026, 1, 10, 9, 0))));
        // repository returns the movements of all accounts in arbitrary order;
        // ids act as the tie-breaker when two movements share the same date
        MetalTransaction backdated = new MetalTransaction(bullion, MetalTransactionType.ADD,
                MetalType.GOLD, new BigDecimal("30.000"),
                new BigDecimal("5000.0000"), new BigDecimal("150000.00"), LocalDate.of(2026, 1, 5));
        backdated.setId(31L);
        MetalTransaction topUp = new MetalTransaction(coins, MetalTransactionType.ADD,
                MetalType.GOLD, new BigDecimal("20.000"),
                new BigDecimal("5100.0000"), new BigDecimal("102000.00"), LocalDate.of(2026, 1, 12));
        topUp.setId(32L);
        MetalTransaction sale = new MetalTransaction(coins, MetalTransactionType.WITHDRAW,
                MetalType.GOLD, new BigDecimal("5.000"),
                new BigDecimal("5200.0000"), new BigDecimal("26000.00"), LocalDate.of(2026, 2, 1));
        sale.setId(33L);
        MetalTransaction silverPurchase = new MetalTransaction(silver, MetalTransactionType.ADD,
                MetalType.SILVER, new BigDecimal("500.000"),
                new BigDecimal("60.0000"), new BigDecimal("30000.00"), LocalDate.of(2026, 1, 20));
        silverPurchase.setId(34L);
        when(metalTransactionRepository.findAll())
                .thenReturn(List.of(sale, silverPurchase, topUp, backdated));

        BalanceHistoryDto dto = service.getBalanceHistory();

        // fiat currencies first (enum order), then the held metals gold, silver
        assertThat(dto.currencies()).containsExactly("UAH", "XAU", "XAG");

        // gold: movements across BOTH accounts aggregated, withdrawals subtracted,
        // each step dated with the user-entered movement date
        List<BalanceStepDto> goldSteps = dto.stepsByCurrency().get("XAU");
        assertThat(goldSteps).hasSize(3);
        assertThat(goldSteps.get(0).date()).isEqualTo(LocalDate.of(2026, 1, 5));
        assertThat(goldSteps.get(0).balanceAfter()).isEqualByComparingTo("30.000");
        assertThat(goldSteps.get(1).date()).isEqualTo(LocalDate.of(2026, 1, 12));
        assertThat(goldSteps.get(1).balanceAfter()).isEqualByComparingTo("50.000");
        assertThat(goldSteps.get(2).date()).isEqualTo(LocalDate.of(2026, 2, 1));
        assertThat(goldSteps.get(2).balanceAfter()).isEqualByComparingTo("45.000");

        List<BalanceStepDto> silverSteps = dto.stepsByCurrency().get("XAG");
        assertThat(silverSteps).hasSize(1);
        assertThat(silverSteps.get(0).balanceAfter()).isEqualByComparingTo("500.000");

        // the money ledger is unaffected by the metal movements
        assertThat(dto.stepsByCurrency().get("UAH")).hasSize(1);
        assertThat(dto.stepsByCurrency().get("UAH").get(0).balanceAfter())
                .isEqualByComparingTo("700.00");
    }

    @Test
    @DisplayName("Metals without any movement are not listed in the switcher")
    void metalsWithoutMovementsAreNotListed() {
        when(transactionRepository.findAll()).thenReturn(List.of(
                tx(wallet, TransactionType.DEPOSIT, "700.00", LocalDateTime.of(2026, 1, 10, 9, 0))));
        when(metalTransactionRepository.findAll()).thenReturn(List.of());

        BalanceHistoryDto dto = service.getBalanceHistory();

        assertThat(dto.currencies()).containsExactly("UAH");
    }
}
