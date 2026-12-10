package com.dnu.sfm.service.impl;

import com.dnu.sfm.dto.MetalPurchaseAggregateDto;
import com.dnu.sfm.dto.MetalTransactionDto;
import com.dnu.sfm.dto.PreciousMetalAccountDto;
import com.dnu.sfm.exception.AccountNotFoundException;
import com.dnu.sfm.exception.InactiveAccountException;
import com.dnu.sfm.model.AccountStatus;
import com.dnu.sfm.model.Currency;
import com.dnu.sfm.model.GoldAccount;
import com.dnu.sfm.model.MetalTransaction;
import com.dnu.sfm.model.MetalTransactionType;
import com.dnu.sfm.model.MetalType;
import com.dnu.sfm.model.PreciousMetalAccount;
import com.dnu.sfm.model.SilverAccount;
import com.dnu.sfm.repository.MetalTransactionRepository;
import com.dnu.sfm.repository.PreciousMetalAccountRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PreciousMetalAccountServiceImplTest {

    @Mock
    private PreciousMetalAccountRepository preciousMetalAccountRepository;

    @Mock
    private MetalTransactionRepository metalTransactionRepository;

    @InjectMocks
    private PreciousMetalAccountServiceImpl service;

    private final LocalDate today = LocalDate.now();

    private GoldAccount goldAccount(String name, BigDecimal weight) {
        GoldAccount account = new GoldAccount(name, weight, Currency.USD, today.minusMonths(1));
        account.setId(1L);
        account.setStatus(AccountStatus.ACTIVE);
        return account;
    }

    private SilverAccount silverAccount(String name, BigDecimal weight) {
        SilverAccount account = new SilverAccount(name, weight, Currency.USD, today.minusMonths(1));
        account.setId(2L);
        account.setStatus(AccountStatus.ACTIVE);
        return account;
    }

    private <T extends PreciousMetalAccount> void savesReturnEntity(T account) {
        when(preciousMetalAccountRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        // Lenient: empty accounts never reach the metal transaction repository
        lenient().when(metalTransactionRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
    }

    // ------------------------------------------------------------------
    // Creation
    // ------------------------------------------------------------------

    @Test
    @DisplayName("Creating a GOLD account builds a GoldAccount entity")
    void createGoldAccountDispatchesToGoldAccount() {
        savesReturnEntity(goldAccount("unused", BigDecimal.ZERO));
        PreciousMetalAccountDto dto = new PreciousMetalAccountDto(
                null, "Gold Bars", MetalType.GOLD, Currency.USD,
                AccountStatus.ACTIVE, today, BigDecimal.ZERO, null);

        PreciousMetalAccount created = service.createAccount(dto);

        assertThat(created).isInstanceOf(GoldAccount.class);
        assertThat(created.getMetalType()).isEqualTo(MetalType.GOLD);
        assertThat(created.getTotalWeightGrams()).isEqualByComparingTo(BigDecimal.ZERO);
        verify(metalTransactionRepository, never()).save(any());
    }

    @Test
    @DisplayName("Creating a SILVER account builds a SilverAccount entity")
    void createSilverAccountDispatchesToSilverAccount() {
        savesReturnEntity(silverAccount("unused", BigDecimal.ZERO));
        PreciousMetalAccountDto dto = new PreciousMetalAccountDto(
                null, "Silver Coins", MetalType.SILVER, Currency.USD,
                AccountStatus.ACTIVE, today, BigDecimal.ZERO, null);

        PreciousMetalAccount created = service.createAccount(dto);

        assertThat(created).isInstanceOf(SilverAccount.class);
        assertThat(created.getMetalType()).isEqualTo(MetalType.SILVER);
    }

    @Test
    @DisplayName("An initial weight without a purchase price is rejected")
    void createWithWeightAndNoPriceIsRejected() {
        PreciousMetalAccountDto dto = new PreciousMetalAccountDto(
                null, "Gold Bars", MetalType.GOLD, Currency.USD,
                AccountStatus.ACTIVE, today, new BigDecimal("10.000"), null);

        assertThatThrownBy(() -> service.createAccount(dto))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("price per gram");

        verifyNoInteractions(metalTransactionRepository);
    }

    @Test
    @DisplayName("An initial weight registers the opening stock as the first ADD transaction")
    void createWithWeightRegistersOpeningStockTransaction() {
        savesReturnEntity(goldAccount("unused", BigDecimal.ZERO));
        PreciousMetalAccountDto dto = new PreciousMetalAccountDto(
                null, "Gold Bars", MetalType.GOLD, Currency.USD,
                AccountStatus.ACTIVE, today, new BigDecimal("10.000"), new BigDecimal("60.0000"));

        PreciousMetalAccount created = service.createAccount(dto);

        assertThat(created.getBalance()).isEqualByComparingTo(new BigDecimal("600.00"));

        ArgumentCaptor<MetalTransaction> captor = ArgumentCaptor.forClass(MetalTransaction.class);
        verify(metalTransactionRepository).save(captor.capture());
        MetalTransaction tx = captor.getValue();
        assertThat(tx.getType()).isEqualTo(MetalTransactionType.ADD);
        assertThat(tx.getMetalType()).isEqualTo(MetalType.GOLD);
        assertThat(tx.getWeightGrams()).isEqualByComparingTo(new BigDecimal("10.000"));
        assertThat(tx.getPricePerGram()).isEqualByComparingTo(new BigDecimal("60.0000"));
        assertThat(tx.getTotalValue()).isEqualByComparingTo(new BigDecimal("600.00"));
        assertThat(tx.getDate()).isEqualTo(today);
    }

    // ------------------------------------------------------------------
    // Add metal
    // ------------------------------------------------------------------

    @Test
    @DisplayName("Adding metal with no explicit account auto-selects the single gold account")
    void addMetalAutoSelectsSingleAccount() {
        GoldAccount account = goldAccount("Gold Bars", new BigDecimal("50.000"));
        when(preciousMetalAccountRepository.findAllByMetalTypeOrderByNameAsc(MetalType.GOLD))
                .thenReturn(List.of(account));
        savesReturnEntity(account);

        PreciousMetalAccount result = service.addMetal(null, MetalType.GOLD,
                new BigDecimal("10.000"), new BigDecimal("65.0000"), today);

        assertThat(result.getTotalWeightGrams()).isEqualByComparingTo(new BigDecimal("60.000"));
        assertThat(result.getBalance()).isEqualByComparingTo(new BigDecimal("650.00"));

        ArgumentCaptor<MetalTransaction> captor = ArgumentCaptor.forClass(MetalTransaction.class);
        verify(metalTransactionRepository).save(captor.capture());
        MetalTransaction tx = captor.getValue();
        assertThat(tx.getAccount()).isSameAs(account);
        assertThat(tx.getType()).isEqualTo(MetalTransactionType.ADD);
        assertThat(tx.getMetalType()).isEqualTo(MetalType.GOLD);
        assertThat(tx.getWeightGrams()).isEqualByComparingTo(new BigDecimal("10.000"));
        assertThat(tx.getPricePerGram()).isEqualByComparingTo(new BigDecimal("65.0000"));
        assertThat(tx.getTotalValue()).isEqualByComparingTo(new BigDecimal("650.00"));
        assertThat(tx.getDate()).isEqualTo(today);
    }

    @Test
    @DisplayName("Adding metal fails when no account of that metal exists")
    void addMetalFailsWhenNoAccountExists() {
        when(preciousMetalAccountRepository.findAllByMetalTypeOrderByNameAsc(MetalType.GOLD))
                .thenReturn(List.of());

        assertThatThrownBy(() -> service.addMetal(null, MetalType.GOLD,
                new BigDecimal("10.000"), new BigDecimal("65.0000"), today))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("No gold account exists");

        verifyNoInteractions(metalTransactionRepository);
    }

    @Test
    @DisplayName("Adding metal fails when several accounts of the metal exist and none is chosen")
    void addMetalFailsWhenMultipleAccountsExist() {
        GoldAccount a = goldAccount("Gold Bars", BigDecimal.ZERO);
        GoldAccount b = goldAccount("Gold Coins", BigDecimal.ZERO);
        when(preciousMetalAccountRepository.findAllByMetalTypeOrderByNameAsc(MetalType.GOLD))
                .thenReturn(List.of(a, b));

        assertThatThrownBy(() -> service.addMetal(null, MetalType.GOLD,
                new BigDecimal("10.000"), new BigDecimal("65.0000"), today))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Multiple gold accounts exist");

        verify(preciousMetalAccountRepository, never()).save(any());
        verifyNoInteractions(metalTransactionRepository);
    }

    @Test
    @DisplayName("An explicit account of the wrong metal is rejected")
    void addMetalRejectsWrongMetalAccount() {
        SilverAccount silver = silverAccount("Silver Coins", BigDecimal.ZERO);
        when(preciousMetalAccountRepository.findById(2L)).thenReturn(Optional.of(silver));

        assertThatThrownBy(() -> service.addMetal(2L, MetalType.GOLD,
                new BigDecimal("10.000"), new BigDecimal("65.0000"), today))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("holds silver")
                .hasMessageContaining("requires gold");

        verifyNoInteractions(metalTransactionRepository);
    }

    @Test
    @DisplayName("Adding metal to a non-ACTIVE account is rejected")
    void addMetalRejectsInactiveAccount() {
        GoldAccount account = goldAccount("Gold Bars", BigDecimal.ZERO);
        account.setStatus(AccountStatus.FROZEN);
        when(preciousMetalAccountRepository.findAllByMetalTypeOrderByNameAsc(MetalType.GOLD))
                .thenReturn(List.of(account));

        assertThatThrownBy(() -> service.addMetal(null, MetalType.GOLD,
                new BigDecimal("10.000"), new BigDecimal("65.0000"), today))
                .isInstanceOf(InactiveAccountException.class)
                .hasMessageContaining("Gold Bars");

        verify(preciousMetalAccountRepository, never()).save(any());
    }

    @Test
    @DisplayName("Non-positive weight or price is rejected")
    void addMetalRejectsNonPositiveWeightAndPrice() {
        assertThatThrownBy(() -> service.addMetal(1L, MetalType.GOLD,
                BigDecimal.ZERO, new BigDecimal("65.0000"), today))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Metal weight must be positive");

        assertThatThrownBy(() -> service.addMetal(1L, MetalType.GOLD,
                new BigDecimal("10.000"), new BigDecimal("-1"), today))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Price per gram must be positive");

        verifyNoInteractions(preciousMetalAccountRepository);
        verifyNoInteractions(metalTransactionRepository);
    }

    // ------------------------------------------------------------------
    // Withdraw metal
    // ------------------------------------------------------------------

    @Test
    @DisplayName("Withdrawing metal reduces weight, value and registers a WITHDRAW transaction")
    void withdrawMetalUpdatesAccountAndRegistersTransaction() {
        GoldAccount account = goldAccount("Gold Bars", new BigDecimal("100.000"));
        account.setBalance(new BigDecimal("6000.00"));
        when(preciousMetalAccountRepository.findById(1L)).thenReturn(Optional.of(account));
        savesReturnEntity(account);

        PreciousMetalAccount result = service.withdrawMetal(1L, MetalType.GOLD,
                new BigDecimal("40.000"), new BigDecimal("70.0000"), today);

        assertThat(result.getTotalWeightGrams()).isEqualByComparingTo(new BigDecimal("60.000"));
        assertThat(result.getBalance()).isEqualByComparingTo(new BigDecimal("3200.00"));

        ArgumentCaptor<MetalTransaction> captor = ArgumentCaptor.forClass(MetalTransaction.class);
        verify(metalTransactionRepository).save(captor.capture());
        MetalTransaction tx = captor.getValue();
        assertThat(tx.getType()).isEqualTo(MetalTransactionType.WITHDRAW);
        assertThat(tx.getMetalType()).isEqualTo(MetalType.GOLD);
        assertThat(tx.getWeightGrams()).isEqualByComparingTo(new BigDecimal("40.000"));
        assertThat(tx.getPricePerGram()).isEqualByComparingTo(new BigDecimal("70.0000"));
        assertThat(tx.getTotalValue()).isEqualByComparingTo(new BigDecimal("2800.00"));
        assertThat(tx.getDate()).isEqualTo(today);
    }

    @Test
    @DisplayName("Withdrawing more than the holding is rejected")
    void withdrawMoreThanHoldingIsRejected() {
        GoldAccount account = goldAccount("Gold Bars", new BigDecimal("50.000"));
        when(preciousMetalAccountRepository.findById(1L)).thenReturn(Optional.of(account));

        assertThatThrownBy(() -> service.withdrawMetal(1L, MetalType.GOLD,
                new BigDecimal("60.000"), new BigDecimal("70.0000"), today))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Insufficient metal")
                .hasMessageContaining("50.000")
                .hasMessageContaining("60.000");

        verify(preciousMetalAccountRepository, never()).save(any());
        verifyNoInteractions(metalTransactionRepository);
    }

    // ------------------------------------------------------------------
    // History
    // ------------------------------------------------------------------

    @Test
    @DisplayName("Metal history is returned newest first and mapped to DTOs")
    void metalHistoryIsMappedToDtos() {
        GoldAccount account = goldAccount("Gold Bars", new BigDecimal("50.000"));
        when(preciousMetalAccountRepository.findById(1L)).thenReturn(Optional.of(account));
        MetalTransaction add = new MetalTransaction(account, MetalTransactionType.ADD, MetalType.GOLD,
                new BigDecimal("50.000"), new BigDecimal("65.0000"), new BigDecimal("3250.00"),
                today.minusMonths(1));
        MetalTransaction withdraw = new MetalTransaction(account, MetalTransactionType.WITHDRAW, MetalType.GOLD,
                new BigDecimal("5.000"), new BigDecimal("70.0000"), new BigDecimal("350.00"), today);
        when(metalTransactionRepository.findByAccountIdOrderByDateDescIdDesc(1L))
                .thenReturn(List.of(withdraw, add));

        List<MetalTransactionDto> history = service.getMetalTransactions(1L);

        assertThat(history).hasSize(2);
        assertThat(history.get(0).type()).isEqualTo(MetalTransactionType.WITHDRAW);
        assertThat(history.get(0).accountName()).isEqualTo("Gold Bars");
        assertThat(history.get(0).metalType()).isEqualTo(MetalType.GOLD);
        assertThat(history.get(0).currency()).isEqualTo(Currency.USD);
        assertThat(history.get(1).type()).isEqualTo(MetalTransactionType.ADD);
    }

    @Test
    @DisplayName("History of an unknown account raises AccountNotFoundException")
    void metalHistoryOfUnknownAccountFails() {
        when(preciousMetalAccountRepository.findById(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.getMetalTransactions(99L))
                .isInstanceOf(AccountNotFoundException.class)
                .hasMessageContaining("99");
    }

    // ------------------------------------------------------------------
    // Purchase aggregates (home screen metal performance block)
    // ------------------------------------------------------------------

    @Test
    @DisplayName("Purchase aggregates are read from the ADD-movement query")
    void purchaseAggregatesDelegateToAddQuery() {
        List<MetalPurchaseAggregateDto> aggregates = List.of(
                new MetalPurchaseAggregateDto(MetalType.GOLD, Currency.USD,
                        new BigDecimal("70.000"), new BigDecimal("4650.00")));
        when(metalTransactionRepository.aggregateMovementsByMetalAndCurrency(MetalTransactionType.ADD))
                .thenReturn(aggregates);

        assertThat(service.aggregatePurchasesByMetalAndCurrency()).isSameAs(aggregates);
        verify(metalTransactionRepository).aggregateMovementsByMetalAndCurrency(MetalTransactionType.ADD);
        verify(metalTransactionRepository, never())
                .aggregateMovementsByMetalAndCurrency(MetalTransactionType.WITHDRAW);
    }
}
