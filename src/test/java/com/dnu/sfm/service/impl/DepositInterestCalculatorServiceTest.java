package com.dnu.sfm.service.impl;

import com.dnu.sfm.dto.DepositSettlementDto;
import com.dnu.sfm.model.Currency;
import com.dnu.sfm.model.DepositAccount;
import com.dnu.sfm.model.Transaction;
import com.dnu.sfm.model.TransactionType;
import com.dnu.sfm.repository.DepositAccountRepository;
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
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

/**
 * Unit tests for the deposit settlement calculation.
 * <p>
 * Guards the invariant introduced together with the INTEREST transaction type:
 * interest rows already present in the account history (recorded when a deposit
 * is closed) are earnings, not principal - they must never become a tranche and
 * start earning interest again.
 */
@ExtendWith(MockitoExtension.class)
class DepositInterestCalculatorServiceTest {

    @Mock
    private DepositAccountRepository depositAccountRepository;

    @Mock
    private TransactionRepository transactionRepository;

    @InjectMocks
    private DepositInterestCalculatorService service;

    private static final LocalDate START = LocalDate.of(2025, 1, 10);
    private static final LocalDate MATURITY = LocalDate.of(2026, 1, 10);

    private DepositAccount account;

    @BeforeEach
    void setUp() {
        account = new DepositAccount("Term Deposit",
                new BigDecimal("1000.00"), Currency.UAH,
                new BigDecimal("5.5000"), new BigDecimal("5.0000"),
                START, MATURITY);
        account.setId(1L);
    }

    /** Builds a ledger row as it would be persisted by TransactionServiceImp. */
    private Transaction tx(TransactionType type, String amount, LocalDateTime timestamp) {
        return new Transaction(account, type, new BigDecimal(amount), account.getCurrency(),
                new BigDecimal("1000.00"), new BigDecimal("1000.00"),
                new BigDecimal("24.39"), new BigDecimal("22.22"),
                new BigDecimal("41.0000"), new BigDecimal("45.0000"), timestamp);
    }

    @Test
    @DisplayName("An INTEREST row in the history is ignored: it neither compounds nor distorts the settlement")
    void interestRowsInHistoryDoNotCompoundOrDistortSettlement() {
        // Ledger of a deposit whose interest was already credited once (e.g. at
        // an earlier close): the INTEREST row must be skipped, only the
        // principal tranche earns interest
        when(depositAccountRepository.findById(1L)).thenReturn(Optional.of(account));
        when(transactionRepository.findByAccountIdOrderByTimestampDescIdDesc(1L))
                .thenReturn(List.of(
                        tx(TransactionType.INTEREST, "52.25", LocalDateTime.of(2026, 1, 11, 10, 0)),
                        tx(TransactionType.DEPOSIT, "1000.00", LocalDateTime.of(2025, 1, 10, 9, 0))));

        DepositSettlementDto dto = service.calculateSettlement(1L);

        // 1000.00 x 5.5% x 365/365 = 55.00 gross, 2.75 tax, 52.25 net -
        // identical to a ledger without the INTEREST row
        assertThat(dto.tranches()).hasSize(1);
        assertThat(dto.tranches().get(0).amount()).isEqualByComparingTo("1000.00");
        assertThat(dto.grossInterest()).isEqualByComparingTo("55.00");
        assertThat(dto.taxWithheld()).isEqualByComparingTo("2.75");
        assertThat(dto.netInterest()).isEqualByComparingTo("52.25");
        assertThat(dto.finalPayout()).isEqualByComparingTo("1052.25");
    }

    @Test
    @DisplayName("Fresh deposit: single principal tranche earns simple interest over the full term")
    void settlementComputesTrancheInterestForFreshDeposit() {
        when(depositAccountRepository.findById(1L)).thenReturn(Optional.of(account));
        when(transactionRepository.findByAccountIdOrderByTimestampDescIdDesc(1L))
                .thenReturn(List.of(
                        tx(TransactionType.DEPOSIT, "1000.00", LocalDateTime.of(2025, 1, 10, 9, 0))));

        DepositSettlementDto dto = service.calculateSettlement(1L);

        assertThat(dto.totalPrincipal()).isEqualByComparingTo("1000.00");
        assertThat(dto.grossInterest()).isEqualByComparingTo("55.00");
        assertThat(dto.taxWithheld()).isEqualByComparingTo("2.75");
        assertThat(dto.netInterest()).isEqualByComparingTo("52.25");
        assertThat(dto.finalPayout()).isEqualByComparingTo("1052.25");
    }
}
