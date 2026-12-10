package com.dnu.sfm.service.impl;

import com.dnu.sfm.dto.PortfolioAllocationDto;
import com.dnu.sfm.model.Account;
import com.dnu.sfm.model.CashAccount;
import com.dnu.sfm.model.Currency;
import com.dnu.sfm.model.DepositAccount;
import com.dnu.sfm.model.GoldAccount;
import com.dnu.sfm.model.NbuMetalPrice;
import com.dnu.sfm.model.PreciousMetalAccount;
import com.dnu.sfm.service.AccountService;
import com.dnu.sfm.service.ExchangeRateProviderService;
import com.dnu.sfm.service.NbuMetalPriceService;
import com.dnu.sfm.service.PreciousMetalAccountService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

/**
 * Verifies the portfolio composition behind the home-page allocation doughnut
 * chart: the principal is split between cash and deposit accounts per currency
 * and valued in UAH at the current NBU exchange rates, while precious metal
 * holdings are valued at the current NBU accounting prices per gram.
 * <p>
 * The same principal-only rules as the total-balance valuation apply: deposit
 * accrued interest is never counted, and metal accounts are excluded from the
 * money balances (their recorded {@code balance} reflects purchase-time
 * prices).
 */
@ExtendWith(MockitoExtension.class)
class PortfolioValuationServiceImplAllocationTest {

    private static final LocalDate PRICE_DATE = LocalDate.of(2026, 12, 6);

    @Mock
    private AccountService accountService;

    @Mock
    private ExchangeRateProviderService exchangeRateProviderService;

    @Mock
    private PreciousMetalAccountService preciousMetalAccountService;

    @Mock
    private NbuMetalPriceService nbuMetalPriceService;

    @InjectMocks
    private PortfolioValuationServiceImpl service;

    private static NbuMetalPrice price(String valCode, String ratePerOunce) {
        return new NbuMetalPrice(PRICE_DATE, valCode, null, null, null,
                new BigDecimal(ratePerOunce), 1, null);
    }

    private static CashAccount cash(String name, String balance, Currency currency) {
        CashAccount account = new CashAccount();
        account.setName(name);
        account.setBalance(new BigDecimal(balance));
        account.setCurrency(currency);
        return account;
    }

    private static DepositAccount deposit(String name, String principal, String accruedInterest,
                                          Currency currency) {
        DepositAccount account = new DepositAccount(
                name,
                new BigDecimal(principal),
                currency,
                new BigDecimal("10.0000"),
                BigDecimal.ZERO,
                PRICE_DATE.minusMonths(6),
                PRICE_DATE.plusMonths(6));
        // accrued interest lives outside Account.balance and must never be counted
        account.setAccruedInterest(new BigDecimal(accruedInterest));
        return account;
    }

    private static GoldAccount gold(String name, String weight, String recordedBalance) {
        GoldAccount account = new GoldAccount(name, new BigDecimal(weight), Currency.USD,
                PRICE_DATE.minusMonths(1));
        account.setBalance(new BigDecimal(recordedBalance));
        return account;
    }

    private void mockFiatRates(String usd, String eur) {
        Map<String, BigDecimal> rates = new HashMap<>();
        if (usd != null) {
            rates.put("USD", new BigDecimal(usd));
        }
        if (eur != null) {
            rates.put("EUR", new BigDecimal(eur));
        }
        lenient().when(exchangeRateProviderService.getEffectiveRatesForDate(
                LocalDate.now())).thenReturn(rates);
    }

    private List<PreciousMetalAccount> goldVault() {
        // 50 g x 5,404.3052 UAH/g = 270,215.26 UAH at the CURRENT price
        return List.of(gold("Gold Bullion Vault", "50.000", "250000.00"));
    }

    @Test
    @DisplayName("Allocation splits cash vs deposits per currency and adds metals at NBU prices")
    void allocationSplitsCashDepositsAndMetals() {
        List<Account> accounts = new ArrayList<>();
        accounts.add(cash("USD Wallet", "1000.00", Currency.USD));
        accounts.add(cash("UAH Cash", "20000.00", Currency.UAH));
        accounts.add(deposit("USD Term Deposit", "500.00", "123.45", Currency.USD));
        accounts.add(deposit("EUR Term Deposit", "200.00", "0.00", Currency.EUR));
        accounts.addAll(goldVault());
        when(accountService.getAllAccounts()).thenReturn(accounts);
        when(preciousMetalAccountService.getAllAccounts()).thenReturn(goldVault());
        when(nbuMetalPriceService.getLatestPrices()).thenReturn(List.of(
                price("XAU", "168092.68"),   // 5,404.3052 UAH/g
                price("XAG", "2084.16")));   // 67.0073 UAH/g
        mockFiatRates("41.5", "45");

        PortfolioAllocationDto allocation = service.getPortfolioAllocation();

        // cash: 1000 x 41.5 + 20000 = 61,500.00; deposits: 500 x 41.5 + 200 x 45 = 29,750.00
        assertThat(allocation.cashInUah()).isEqualByComparingTo("61500.00");
        assertThat(allocation.depositsInUah()).isEqualByComparingTo("29750.00");
        // accrued deposit interest (123.45) is NOT counted anywhere
        assertThat(allocation.totalInUah()).isEqualByComparingTo("361465.26");

        // per-currency money view: USD 1500 x 41.5, EUR 200 x 45, UAH 20000
        assertThat(allocation.byCurrencyInUah().get(Currency.USD)).isEqualByComparingTo("62250.00");
        assertThat(allocation.byCurrencyInUah().get(Currency.EUR)).isEqualByComparingTo("9000.00");
        assertThat(allocation.byCurrencyInUah().get(Currency.UAH)).isEqualByComparingTo("20000.00");

        // native-amount breakdown keeps cash and deposits apart
        assertThat(allocation.cashByCurrency().get(Currency.USD)).isEqualByComparingTo("1000.00");
        assertThat(allocation.depositsByCurrency().get(Currency.USD)).isEqualByComparingTo("500.00");
        assertThat(allocation.depositsByCurrency().get(Currency.EUR)).isEqualByComparingTo("200.00");

        // metals valued at the current price, NOT at the recorded 250,000
        assertThat(allocation.metalValueInUah()).isEqualByComparingTo("270215.26");
    }

    @Test
    @DisplayName("A missing fiat rate hides every UAH money figure while metals stay computed")
    void missingFiatRateHidesMoneyValuation() {
        List<Account> accounts = new ArrayList<>(List.of(
                cash("USD Wallet", "1000.00", Currency.USD)));
        accounts.addAll(goldVault());
        when(accountService.getAllAccounts()).thenReturn(accounts);
        when(preciousMetalAccountService.getAllAccounts()).thenReturn(goldVault());
        when(nbuMetalPriceService.getLatestPrices()).thenReturn(List.of(
                price("XAU", "168092.68")));
        mockFiatRates("41.5", null); // EUR rate unavailable

        PortfolioAllocationDto allocation = service.getPortfolioAllocation();

        assertThat(allocation.cashInUah()).isNull();
        assertThat(allocation.depositsInUah()).isNull();
        assertThat(allocation.byCurrencyInUah()).isNull();
        assertThat(allocation.totalInUah()).isNull();
        // metals are priced in UAH directly and stay computable
        assertThat(allocation.metalValueInUah()).isEqualByComparingTo("270215.26");
    }

    @Test
    @DisplayName("A held metal without a stored NBU price hides the grand total but keeps the money split")
    void heldMetalWithoutPriceHidesTotalOnly() {
        List<Account> accounts = new ArrayList<>();
        accounts.add(cash("UAH Cash", "20000.00", Currency.UAH));
        accounts.add(deposit("USD Term Deposit", "500.00", "0.00", Currency.USD));
        accounts.addAll(goldVault());
        when(accountService.getAllAccounts()).thenReturn(accounts);
        when(preciousMetalAccountService.getAllAccounts()).thenReturn(goldVault());
        when(nbuMetalPriceService.getLatestPrices()).thenReturn(List.of()); // NBU never ingested
        mockFiatRates("41.5", "45");

        PortfolioAllocationDto allocation = service.getPortfolioAllocation();

        assertThat(allocation.metalValueInUah()).isNull();
        assertThat(allocation.totalInUah()).isNull();
        // the money split stays computable for the chart
        assertThat(allocation.cashInUah()).isEqualByComparingTo("20000.00");
        assertThat(allocation.depositsInUah()).isEqualByComparingTo("20750.00");
    }

    @Test
    @DisplayName("An empty portfolio yields zero slices in every breakdown")
    void emptyPortfolioYieldsZeros() {
        when(accountService.getAllAccounts()).thenReturn(List.of());
        when(preciousMetalAccountService.getAllAccounts()).thenReturn(List.of());
        lenient().when(nbuMetalPriceService.getLatestPrices()).thenReturn(List.of());
        mockFiatRates("41.5", "45");

        PortfolioAllocationDto allocation = service.getPortfolioAllocation();

        assertThat(allocation.cashInUah()).isEqualByComparingTo("0");
        assertThat(allocation.depositsInUah()).isEqualByComparingTo("0");
        assertThat(allocation.metalValueInUah()).isEqualByComparingTo("0");
        assertThat(allocation.totalInUah()).isEqualByComparingTo("0.00");
        assertThat(allocation.cashByCurrency().get(Currency.USD)).isEqualByComparingTo("0");
        assertThat(allocation.depositsByCurrency().get(Currency.EUR)).isEqualByComparingTo("0");
    }

    @Test
    @DisplayName("Metal accounts never enter the cash or deposit breakdowns")
    void metalAccountsExcludedFromMoneyBreakdown() {
        List<Account> accounts = new ArrayList<>(goldVault());
        when(accountService.getAllAccounts()).thenReturn(accounts);
        when(preciousMetalAccountService.getAllAccounts()).thenReturn(goldVault());
        when(nbuMetalPriceService.getLatestPrices()).thenReturn(List.of(
                price("XAU", "168092.68")));
        mockFiatRates("41.5", "45");

        PortfolioAllocationDto allocation = service.getPortfolioAllocation();

        assertThat(allocation.cashInUah()).isEqualByComparingTo("0");
        assertThat(allocation.depositsInUah()).isEqualByComparingTo("0");
        assertThat(allocation.metalValueInUah()).isEqualByComparingTo("270215.26");
        assertThat(allocation.totalInUah()).isEqualByComparingTo("270215.26");
    }
}
