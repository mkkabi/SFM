package com.dnu.sfm.service.impl;

import com.dnu.sfm.dto.MarketPortfolioSummaryDto;
import com.dnu.sfm.model.Account;
import com.dnu.sfm.model.CashAccount;
import com.dnu.sfm.model.Currency;
import com.dnu.sfm.model.GoldAccount;
import com.dnu.sfm.model.MarketCurrencyExchange;
import com.dnu.sfm.model.MetalType;
import com.dnu.sfm.model.PreciousMetalAccount;
import com.dnu.sfm.model.UserMetalPrice;
import com.dnu.sfm.service.AccountService;
import com.dnu.sfm.service.ExchangeRateProviderService;
import com.dnu.sfm.service.MarketCurrencyExchangeService;
import com.dnu.sfm.service.NbuMetalPriceService;
import com.dnu.sfm.service.PreciousMetalAccountService;
import com.dnu.sfm.service.UserMetalPriceService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

/**
 * Verifies the "Total Balance Market price" valuation behind the home screen.
 * The block expresses the whole portfolio in EVERY currency at the market
 * exchange rates the user entered in "Settings -&gt; Exchange Rates": the
 * target balance stays as-is, every other holding is sold for UAH at the buy
 * price of its currency and the target currency is bought at its sell price
 * (cross rate {@code buy(held) / sell(target)}), and when the user entered
 * only one side of a quote, that side is used for both directions. Precious
 * metal holdings are valued at the prices the user entered in "Settings
 * -&gt; Set Metal Prices" ({@code UserMetalPrice}) and follow the same rule
 * with their price currency - a metal priced in the target currency needs no
 * conversion.
 * <p>
 * Reference example (the acceptance case): 100 USD + 150 EUR held, USD quoted
 * 45/47 and EUR quoted 50/55 - the portfolio is worth
 * {@code 100 + 150 x 50/47 = 259.57} USD,
 * {@code 150 + 100 x 45/55 = 231.82} EUR and
 * {@code 100 x 45 + 150 x 50 = 12,000.00} UAH.
 * <p>
 * The same aggregation rules as the NBU-based total apply: precious metal
 * accounts must NOT be counted in the per-currency money balances (their
 * recorded balance reflects purchase-time prices), and deposit interest is
 * never part of the balances. A currency with no funds in any account does
 * not need a quote to contribute, because a zero balance is worth zero.
 */
@ExtendWith(MockitoExtension.class)
class PortfolioValuationServiceImplMarketBalanceTest {

    private static final LocalDate PRICE_DATE = LocalDate.of(2026, 12, 6);

    @Mock
    private AccountService accountService;

    @Mock
    private ExchangeRateProviderService exchangeRateProviderService;

    @Mock
    private PreciousMetalAccountService preciousMetalAccountService;

    @Mock
    private NbuMetalPriceService nbuMetalPriceService;

    @Mock
    private UserMetalPriceService userMetalPriceService;

    @Mock
    private MarketCurrencyExchangeService marketCurrencyExchangeService;

    @InjectMocks
    private PortfolioValuationServiceImpl service;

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

    private static MarketCurrencyExchange market(Currency currency, String buy, String sell) {
        return new MarketCurrencyExchange(currency,
                buy != null ? new BigDecimal(buy) : null,
                sell != null ? new BigDecimal(sell) : null,
                PRICE_DATE);
    }

    private static UserMetalPrice userPrice(MetalType metalType, String pricePerGram, Currency currency) {
        return new UserMetalPrice(metalType, new BigDecimal(pricePerGram), currency, PRICE_DATE);
    }

    /** USD 1000 + EUR 500 + UAH 20000 of money; the market quotes of USD and EUR. */
    private List<Account> fiatPortfolio() {
        return List.of(
                cash("USD Wallet", "1000.00", Currency.USD),
                cash("EUR Cash", "500.00", Currency.EUR),
                cash("UAH Cash", "20000.00", Currency.UAH));
    }

    private void mockMarketRates(MarketCurrencyExchange... rates) {
        when(marketCurrencyExchangeService.getLatestRates()).thenReturn(List.of(rates));
    }

    @Test
    @DisplayName("The acceptance case: 100 USD + 150 EUR at USD 45/47 and EUR 50/55 "
            + "= 259.57 USD, 231.82 EUR and 12,000.00 UAH")
    void userExampleTotalsPerCurrency() {
        // the buy price is what the market pays for a held currency, the sell
        // price is what it charges for the target currency
        when(accountService.getAllAccounts()).thenReturn(List.of(
                cash("USD Wallet", "100", Currency.USD),
                cash("EUR Cash", "150", Currency.EUR)));
        when(preciousMetalAccountService.getAllAccounts()).thenReturn(List.of());
        mockMarketRates(
                market(Currency.USD, "45", "47"),
                market(Currency.EUR, "50", "55"));

        MarketPortfolioSummaryDto summary = service.getMarketPricePortfolioSummary();

        // total in USD = 100 + 150 x buy(EUR)=50 / sell(USD)=47 = 259.574... -> 259.57
        assertThat(summary.totalByCurrency().get(Currency.USD)).isEqualByComparingTo("259.57");
        // total in EUR = 150 + 100 x buy(USD)=45 / sell(EUR)=55 = 231.818... -> 231.82
        assertThat(summary.totalByCurrency().get(Currency.EUR)).isEqualByComparingTo("231.82");
        // total in UAH = 100 x 45 + 150 x 50 = 12,000.00 (sell(UAH) = 1)
        assertThat(summary.totalByCurrency().get(Currency.UAH)).isEqualByComparingTo("12000.00");
        assertThat(summary.totalInUah()).isEqualByComparingTo("12000.00");

        // no metals -> zero metal value
        assertThat(summary.metalValueInUah()).isEqualByComparingTo("0");
        assertThat(summary.marketRatesConfigured()).isTrue();
        assertThat(summary.marketRateDates().get(Currency.USD)).isEqualTo(PRICE_DATE);

        // the balances stay untouched per currency
        assertThat(summary.balancesByCurrency().get(Currency.USD)).isEqualByComparingTo("100");
        assertThat(summary.balancesByCurrency().get(Currency.EUR)).isEqualByComparingTo("150");
        assertThat(summary.balancesByCurrency().get(Currency.UAH)).isEqualByComparingTo("0");
        assertThat(summary.accountCount()).isEqualTo(2);
    }

    @Test
    @DisplayName("A UAH balance is divided by the target sell price in the foreign totals")
    void uahBalanceConvertsIntoForeignTotalsAtSellPrice() {
        when(accountService.getAllAccounts()).thenReturn(List.of(
                cash("USD Wallet", "100", Currency.USD),
                cash("EUR Cash", "150", Currency.EUR),
                cash("UAH Cash", "20000", Currency.UAH)));
        when(preciousMetalAccountService.getAllAccounts()).thenReturn(List.of());
        mockMarketRates(
                market(Currency.USD, "45", "47"),
                market(Currency.EUR, "50", "55"));

        MarketPortfolioSummaryDto summary = service.getMarketPricePortfolioSummary();

        // total in USD = 100 + 150 x 50/47 + 20000/47 = 685.106... -> 685.11
        assertThat(summary.totalByCurrency().get(Currency.USD)).isEqualByComparingTo("685.11");
        // total in EUR = 150 + 100 x 45/55 + 20000/55 = 595.454... -> 595.45
        assertThat(summary.totalByCurrency().get(Currency.EUR)).isEqualByComparingTo("595.45");
        // total in UAH = 20000 + 100 x 45 + 150 x 50 = 32,000.00
        assertThat(summary.totalByCurrency().get(Currency.UAH)).isEqualByComparingTo("32000.00");
        assertThat(summary.totalInUah()).isEqualByComparingTo("32000.00");
    }

    @Test
    @DisplayName("A single-sided quote is used for both directions: buy-only USD and sell-only EUR")
    void singleSidedQuoteIsUsedAsIs() {
        when(accountService.getAllAccounts()).thenReturn(fiatPortfolio());
        when(preciousMetalAccountService.getAllAccounts()).thenReturn(List.of());
        mockMarketRates(
                market(Currency.USD, "41.50", null),
                market(Currency.EUR, null, "45.00"));

        MarketPortfolioSummaryDto summary = service.getMarketPricePortfolioSummary();

        // total in UAH = 1000 x 41.50 (buy) + 500 x 45.00 (buy fallback = the
        // single sell side) + 20000 = 84,000.00
        assertThat(summary.totalByCurrency().get(Currency.UAH)).isEqualByComparingTo("84000.00");
        // total in USD = 1000 + 500 x 45/41.50 + 20000/41.50 = 2,024.096... -> 2,024.10
        assertThat(summary.totalByCurrency().get(Currency.USD)).isEqualByComparingTo("2024.10");
        // total in EUR = 500 + 1000 x 41.50/45 + 20000/45 = 1,866.666... -> 1,866.67
        assertThat(summary.totalByCurrency().get(Currency.EUR)).isEqualByComparingTo("1866.67");

        assertThat(summary.metalValueInUah()).isEqualByComparingTo("0");
        assertThat(summary.marketBuyPrices()).containsKey(Currency.USD);
        assertThat(summary.marketSellPrices()).containsKey(Currency.EUR);
    }

    @Test
    @DisplayName("Metals at the user prices are part of every currency total: "
            + "50 g gold at 2,900 $/g with USD 41.20/42.00 and EUR 45.00/45.40")
    void metalsAtUserPricesArePartOfEveryCurrencyTotal() {
        PreciousMetalAccount vault = gold("Gold Bullion Vault", "50.000", "250000.00");
        when(accountService.getAllAccounts()).thenAnswer(inv -> {
            List<Account> all = new ArrayList<>(fiatPortfolio());
            all.add(vault);
            return all;
        });
        when(preciousMetalAccountService.getAllAccounts()).thenReturn(List.of(vault));
        when(userMetalPriceService.getLatestPrices()).thenReturn(List.of(
                userPrice(MetalType.GOLD, "2900.0000", Currency.USD)));
        mockMarketRates(
                market(Currency.USD, "41.20", "42.00"),
                market(Currency.EUR, "45.00", "45.40"));

        MarketPortfolioSummaryDto summary = service.getMarketPricePortfolioSummary();

        // metals: 50 g x 2,900 $/g = 145,000 USD
        // total in UAH = 145,000 x 41.20 + 1000 x 41.20 + 500 x 45.00 + 20000 = 6,057,700.00
        assertThat(summary.metalValueInUah()).isEqualByComparingTo("5974000.00");
        assertThat(summary.totalByCurrency().get(Currency.UAH)).isEqualByComparingTo("6057700.00");
        assertThat(summary.totalInUah()).isEqualByComparingTo("6057700.00");
        // total in USD = 145,000 (priced in USD -> 1:1) + 1000 + 500 x 45/42 + 20000/42 = 147,011.90
        assertThat(summary.totalByCurrency().get(Currency.USD)).isEqualByComparingTo("147011.90");
        // total in EUR = 145,000 x 41.20/45.40 + 1000 x 41.20/45.40 + 20000/45.40 + 500 = 133,433.92
        assertThat(summary.totalByCurrency().get(Currency.EUR)).isEqualByComparingTo("133433.92");

        // the gold account must not appear in the money balances
        assertThat(summary.balancesByCurrency().get(Currency.USD)).isEqualByComparingTo("1000.00");
        assertThat(summary.balancesByCurrency().get(Currency.EUR)).isEqualByComparingTo("500.00");
        assertThat(summary.balancesByCurrency().get(Currency.UAH)).isEqualByComparingTo("20000.00");
        assertThat(summary.accountCount()).isEqualTo(4);
    }

    @Test
    @DisplayName("A user metal price denominated in UAH needs no conversion")
    void userMetalPriceInUahNeedsNoConversion() {
        PreciousMetalAccount vault = gold("Gold Bullion Vault", "50.000", "250000.00");
        when(accountService.getAllAccounts()).thenAnswer(inv -> {
            List<Account> all = new ArrayList<>(fiatPortfolio());
            all.add(vault);
            return all;
        });
        when(preciousMetalAccountService.getAllAccounts()).thenReturn(List.of(vault));
        when(userMetalPriceService.getLatestPrices()).thenReturn(List.of(
                userPrice(MetalType.GOLD, "2750.0000", Currency.UAH)));
        mockMarketRates(
                market(Currency.USD, "41.50", null),
                market(Currency.EUR, null, "45.00"));

        MarketPortfolioSummaryDto summary = service.getMarketPricePortfolioSummary();

        // metals: 50 g x 2,750 UAH/g = 137,500 UAH; money 84,000 -> 221,500.00
        assertThat(summary.metalValueInUah()).isEqualByComparingTo("137500.00");
        assertThat(summary.totalByCurrency().get(Currency.UAH)).isEqualByComparingTo("221500.00");
        // total in USD = 1000 + (22500 + 20000 + 137500)/41.50 = 5,337.349... -> 5,337.35
        assertThat(summary.totalByCurrency().get(Currency.USD)).isEqualByComparingTo("5337.35");
        // total in EUR = 500 + (41500 + 20000 + 137500)/45 = 4,922.222... -> 4,922.22
        assertThat(summary.totalByCurrency().get(Currency.EUR)).isEqualByComparingTo("4922.22");
    }

    @Test
    @DisplayName("Gold and silver weights are summed per metal before the user-price valuation")
    void multipleMetalAccountsAreAggregatedAtUserPrices() {
        PreciousMetalAccount vault = gold("Gold Bullion Vault", "50.000", "250000.00");
        PreciousMetalAccount coins = gold("Gold Coins", "25.000", "125000.00");
        when(accountService.getAllAccounts()).thenAnswer(inv -> {
            List<Account> all = new ArrayList<>(fiatPortfolio());
            all.addAll(List.of(vault, coins));
            return all;
        });
        when(preciousMetalAccountService.getAllAccounts()).thenReturn(List.of(vault, coins));
        when(userMetalPriceService.getLatestPrices()).thenReturn(List.of(
                userPrice(MetalType.GOLD, "2900.0000", Currency.USD)));
        mockMarketRates(
                market(Currency.USD, "41.20", "42.00"),
                market(Currency.EUR, "45.00", "45.40"));

        MarketPortfolioSummaryDto summary = service.getMarketPricePortfolioSummary();

        // 75 g x 2,900 $/g = 217,500 USD; in UAH x 41.20 = 8,961,000
        assertThat(summary.metalValueInUah()).isEqualByComparingTo("8961000.00");
        // total in UAH = 8,961,000 + 1000 x 41.20 + 500 x 45.00 + 20000 = 9,044,700.00
        assertThat(summary.totalByCurrency().get(Currency.UAH)).isEqualByComparingTo("9044700.00");
        assertThat(summary.totalInUah()).isEqualByComparingTo("9044700.00");
    }

    @Test
    @DisplayName("A metal priced in the target currency needs no quote: EUR cash + EUR-priced gold "
            + "have a EUR total even without any saved market rate")
    void metalPricedInTargetCurrencyNeedsNoQuote() {
        when(accountService.getAllAccounts()).thenReturn(List.of(
                cash("EUR Cash", "500.00", Currency.EUR)));
        when(preciousMetalAccountService.getAllAccounts()).thenReturn(List.of(
                gold("Gold Bullion Vault", "50.000", "250000.00")));
        when(userMetalPriceService.getLatestPrices()).thenReturn(List.of(
                userPrice(MetalType.GOLD, "2500.0000", Currency.EUR)));
        when(marketCurrencyExchangeService.getLatestRates()).thenReturn(List.of());

        MarketPortfolioSummaryDto summary = service.getMarketPricePortfolioSummary();

        // total in EUR = 500 + 50 g x 2,500 EUR/g = 125,500.00 - no FX needed
        assertThat(summary.totalByCurrency().get(Currency.EUR)).isEqualByComparingTo("125500.00");
        // the other totals need quotes that were never entered
        assertThat(summary.totalByCurrency()).doesNotContainKeys(Currency.USD, Currency.UAH);
        assertThat(summary.totalInUah()).isNull();
        assertThat(summary.metalValueInUah()).isNull();
        assertThat(summary.marketRatesConfigured()).isFalse();
    }

    @Test
    @DisplayName("A held metal without a user price hides the market-price totals")
    void heldMetalWithoutUserPriceHidesTotals() {
        PreciousMetalAccount vault = gold("Gold Bullion Vault", "50.000", "250000.00");
        when(accountService.getAllAccounts()).thenAnswer(inv -> {
            List<Account> all = new ArrayList<>(fiatPortfolio());
            all.add(vault);
            return all;
        });
        when(preciousMetalAccountService.getAllAccounts()).thenReturn(List.of(vault));
        when(userMetalPriceService.getLatestPrices()).thenReturn(List.of()); // no prices entered
        mockMarketRates(market(Currency.USD, "41.20", "42.00"));

        MarketPortfolioSummaryDto summary = service.getMarketPricePortfolioSummary();

        assertThat(summary.metalValueInUah()).isNull();
        assertThat(summary.totalInUah()).isNull();
        assertThat(summary.totalByCurrency()).isEmpty();
        // the money breakdown stays available for the view
        assertThat(summary.balancesByCurrency().get(Currency.USD)).isEqualByComparingTo("1000.00");
    }

    @Test
    @DisplayName("A metal priced in a currency without a market quote hides the totals")
    void metalPriceCurrencyWithoutMarketQuoteHidesTotals() {
        // USD + UAH money only: the EUR balance is zero, so no EUR quote is
        // needed for the fiat part, but the metal price is denominated in EUR
        List<Account> accounts = List.of(
                cash("USD Wallet", "1000.00", Currency.USD),
                cash("UAH Cash", "20000.00", Currency.UAH));
        PreciousMetalAccount vault = gold("Gold Bullion Vault", "50.000", "250000.00");
        when(accountService.getAllAccounts()).thenAnswer(inv -> {
            List<Account> all = new ArrayList<>(accounts);
            all.add(vault);
            return all;
        });
        when(preciousMetalAccountService.getAllAccounts()).thenReturn(List.of(vault));
        when(userMetalPriceService.getLatestPrices()).thenReturn(List.of(
                userPrice(MetalType.GOLD, "2800.0000", Currency.EUR)));
        mockMarketRates(market(Currency.USD, "41.50", null));

        MarketPortfolioSummaryDto summary = service.getMarketPricePortfolioSummary();

        assertThat(summary.metalValueInUah()).isNull();
        assertThat(summary.totalInUah()).isNull();
        assertThat(summary.totalByCurrency()).isEmpty();
        assertThat(summary.marketRatesConfigured()).isTrue();
    }

    @Test
    @DisplayName("A held currency without a market quote hides the totals while the metal value stays computed")
    void heldCurrencyWithoutMarketQuoteHidesTotalsButMetalValueRemains() {
        // the fiat portfolio has no metals, so the metal part is zero and never
        // depends on the user prices; the EUR market quote is missing entirely
        when(accountService.getAllAccounts()).thenReturn(fiatPortfolio());
        when(preciousMetalAccountService.getAllAccounts()).thenReturn(List.of());
        mockMarketRates(market(Currency.USD, "41.20", "42.00"));

        MarketPortfolioSummaryDto summary = service.getMarketPricePortfolioSummary();

        assertThat(summary.metalValueInUah()).isEqualByComparingTo("0");
        assertThat(summary.totalInUah()).isNull();
        assertThat(summary.totalByCurrency()).isEmpty();
        assertThat(summary.marketRatesConfigured()).isTrue();
    }

    @Test
    @DisplayName("No market rates at all: the totals stay hidden and the block switches to its enter-rates prompt")
    void noMarketRatesAtAllShowsUnconfiguredState() {
        when(accountService.getAllAccounts()).thenReturn(fiatPortfolio());
        when(preciousMetalAccountService.getAllAccounts()).thenReturn(List.of());
        when(marketCurrencyExchangeService.getLatestRates()).thenReturn(List.of());

        MarketPortfolioSummaryDto summary = service.getMarketPricePortfolioSummary();

        assertThat(summary.marketRatesConfigured()).isFalse();
        assertThat(summary.totalInUah()).isNull();
        assertThat(summary.totalByCurrency()).isEmpty();
        assertThat(summary.metalValueInUah()).isEqualByComparingTo("0");
        // per-currency balances are still listed so the view can show them
        assertThat(summary.balancesByCurrency().get(Currency.USD)).isEqualByComparingTo("1000.00");
    }
}
