package com.dnu.sfm.service.impl;

import com.dnu.sfm.dto.PortfolioSummaryDto;
import com.dnu.sfm.model.CashAccount;
import com.dnu.sfm.model.Currency;
import com.dnu.sfm.model.GoldAccount;
import com.dnu.sfm.model.Account;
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
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

/**
 * Verifies the "Total Balance (All Accounts)" valuation behind the home screen:
 * money balances (cash + deposits) are converted at the current NBU exchange
 * rates, and precious metal holdings are valued at the current NBU accounting
 * prices per gram - both parts together form the grand total.
 * <p>
 * Precious metal accounts must NOT be counted in the per-currency money
 * balances: their recorded {@code balance} reflects purchase-time prices, and
 * counting them would double count the metals once they are valued at the
 * current prices.
 */
@ExtendWith(MockitoExtension.class)
class PortfolioValuationServiceImplTotalBalanceTest {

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

    private static GoldAccount gold(String name, String weight, String recordedBalance) {
        GoldAccount account = new GoldAccount(name, new BigDecimal(weight), Currency.USD,
                PRICE_DATE.minusMonths(1));
        // the recorded balance is weight x PURCHASE price per gram - here an
        // arbitrary purchase-time value that must never enter the money totals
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

    /** USD 1000 x 41.5 + EUR 500 x 45 + UAH 20000 = 84000.00 UAH of money. */
    private List<Account> fiatPortfolio() {
        return List.of(
                cash("USD Wallet", "1000.00", Currency.USD),
                cash("EUR Cash", "500.00", Currency.EUR),
                cash("UAH Cash", "20000.00", Currency.UAH));
    }

    @Test
    @DisplayName("Grand total = money at NBU rates + metals at current NBU accounting prices")
    void totalIncludesFiatAndMetalValuations() {
        List<PreciousMetalAccount> metals = List.of(
                // 50 g x 5,404.3052 UAH/g = 270,215.26 UAH at the CURRENT price
                gold("Gold Bullion Vault", "50.000", "250000.00"));
        when(accountService.getAllAccounts()).thenAnswer(inv -> {
            List<Account> all = new java.util.ArrayList<>(fiatPortfolio());
            all.addAll(metals);
            return all;
        });
        when(preciousMetalAccountService.getAllAccounts()).thenReturn(metals);
        when(nbuMetalPriceService.getLatestPrices()).thenReturn(List.of(
                price("XAU", "168092.68"),   // 5,404.3052 UAH/g
                price("XAG", "2084.16")));   // 67.0073 UAH/g
        mockFiatRates("41.5", "45");

        PortfolioSummaryDto summary = service.getPortfolioSummary();

        // metals valued at the current price, NOT at the recorded 250,000
        assertThat(summary.metalValueInUah()).isEqualByComparingTo("270215.26");
        // money: 41500 + 22500 + 20000 = 84000; total: 84000 + 270215.26
        assertThat(summary.totalInUah()).isEqualByComparingTo("354215.26");

        // the gold account must not appear in the money balances
        assertThat(summary.balancesByCurrency().get(Currency.USD)).isEqualByComparingTo("1000.00");
        assertThat(summary.balancesByCurrency().get(Currency.EUR)).isEqualByComparingTo("500.00");
        assertThat(summary.balancesByCurrency().get(Currency.UAH)).isEqualByComparingTo("20000.00");
        assertThat(summary.accountCount()).isEqualTo(4);
    }

    @Test
    @DisplayName("Gold and silver are summed per metal before valuation")
    void multipleMetalAccountsAreAggregated() {
        PreciousMetalAccount vault = gold("Gold Bullion Vault", "50.000", "250000.00");
        PreciousMetalAccount coins = gold("Gold Coins", "25.000", "125000.00");
        when(accountService.getAllAccounts()).thenAnswer(inv -> {
            List<Account> all = new java.util.ArrayList<>(fiatPortfolio());
            all.addAll(List.of(vault, coins));
            return all;
        });
        when(preciousMetalAccountService.getAllAccounts()).thenReturn(List.of(vault, coins));
        when(nbuMetalPriceService.getLatestPrices()).thenReturn(List.of(
                price("XAU", "168092.68")));
        mockFiatRates("41.5", "45");

        PortfolioSummaryDto summary = service.getPortfolioSummary();

        // 75 g x 5,404.3052 UAH/g = 405,322.89; money 84,000 -> 489,322.89
        assertThat(summary.metalValueInUah()).isEqualByComparingTo("405322.89");
        assertThat(summary.totalInUah()).isEqualByComparingTo("489322.89");
    }

    @Test
    @DisplayName("No metal accounts: metal value is zero and the total is the money total")
    void fiatOnlyPortfolioHasZeroMetalValue() {
        when(accountService.getAllAccounts()).thenReturn(fiatPortfolio());
        when(preciousMetalAccountService.getAllAccounts()).thenReturn(List.of());
        lenient().when(nbuMetalPriceService.getLatestPrices()).thenReturn(List.of());
        mockFiatRates("41.5", "45");

        PortfolioSummaryDto summary = service.getPortfolioSummary();

        assertThat(summary.metalValueInUah()).isEqualByComparingTo("0");
        assertThat(summary.totalInUah()).isEqualByComparingTo("84000.00");
    }

    @Test
    @DisplayName("A held metal without a stored NBU price hides the grand total")
    void heldMetalWithoutPriceHidesTotal() {
        PreciousMetalAccount vault = gold("Gold Bullion Vault", "50.000", "250000.00");
        when(accountService.getAllAccounts()).thenAnswer(inv -> {
            List<Account> all = new java.util.ArrayList<>(fiatPortfolio());
            all.add(vault);
            return all;
        });
        when(preciousMetalAccountService.getAllAccounts()).thenReturn(List.of(vault));
        when(nbuMetalPriceService.getLatestPrices()).thenReturn(List.of()); // NBU never ingested
        mockFiatRates("41.5", "45");

        PortfolioSummaryDto summary = service.getPortfolioSummary();

        assertThat(summary.metalValueInUah()).isNull();
        assertThat(summary.totalInUah()).isNull();
        // the money part stays computable for the per-currency breakdown
        assertThat(summary.balancesByCurrency().get(Currency.USD)).isEqualByComparingTo("1000.00");
    }

    @Test
    @DisplayName("An empty (zero-weight) metal account never hides the total")
    void zeroWeightMetalAccountDoesNotHideTotal() {
        PreciousMetalAccount empty = gold("Empty Gold Account", "0.000", "0.00");
        when(accountService.getAllAccounts()).thenAnswer(inv -> {
            List<Account> all = new java.util.ArrayList<>(fiatPortfolio());
            all.add(empty);
            return all;
        });
        when(preciousMetalAccountService.getAllAccounts()).thenReturn(List.of(empty));
        when(nbuMetalPriceService.getLatestPrices()).thenReturn(List.of());
        mockFiatRates("41.5", "45");

        PortfolioSummaryDto summary = service.getPortfolioSummary();

        assertThat(summary.metalValueInUah()).isEqualByComparingTo("0");
        assertThat(summary.totalInUah()).isEqualByComparingTo("84000.00");
    }

    @Test
    @DisplayName("A missing fiat rate hides the total while the metal value stays computed")
    void missingFiatRateHidesTotalButMetalValueRemains() {
        PreciousMetalAccount vault = gold("Gold Bullion Vault", "50.000", "250000.00");
        when(accountService.getAllAccounts()).thenAnswer(inv -> {
            List<Account> all = new java.util.ArrayList<>(fiatPortfolio());
            all.add(vault);
            return all;
        });
        when(preciousMetalAccountService.getAllAccounts()).thenReturn(List.of(vault));
        when(nbuMetalPriceService.getLatestPrices()).thenReturn(List.of(
                price("XAU", "168092.68")));
        mockFiatRates("41.5", null); // EUR rate unavailable

        PortfolioSummaryDto summary = service.getPortfolioSummary();

        assertThat(summary.metalValueInUah()).isEqualByComparingTo("270215.26");
        assertThat(summary.totalInUah()).isNull();
    }
}
