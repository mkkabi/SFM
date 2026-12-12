package com.dnu.sfm.service.impl;

import com.dnu.sfm.dto.MetalPerformanceUserDto;
import com.dnu.sfm.dto.MetalPurchaseAggregateDto;
import com.dnu.sfm.model.Currency;
import com.dnu.sfm.model.GoldAccount;
import com.dnu.sfm.model.MetalType;
import com.dnu.sfm.model.NbuMetalPrice;
import com.dnu.sfm.model.SilverAccount;
import com.dnu.sfm.model.UserMetalPrice;
import com.dnu.sfm.service.AccountService;
import com.dnu.sfm.service.ExchangeRateProviderService;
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
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

/**
 * Verifies the "Metal Performance (Your Prices)" computation for the home
 * screen: the holding is valued at the latest user-entered price per gram,
 * the unrealized gain/loss is reported in the currency the price was provided
 * in, purchase costs recorded in that same currency are used as-is (no
 * conversion), and foreign-currency purchases are converted at the current
 * NBU rate before averaging.
 */
@ExtendWith(MockitoExtension.class)
class PortfolioValuationServiceImplUserPricesTest {

    private static final LocalDate PRICE_DATE = LocalDate.of(2026, 12, 6);

    /** XAU 168,092.68 UAH/oz = 5,404.3052 UAH/g (only used by the NBU valuation of the holdings). */
    private static final String XAU_PER_OUNCE = "168092.68";
    private static final String XAG_PER_OUNCE = "2084.16";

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

    @InjectMocks
    private PortfolioValuationServiceImpl service;

    private static NbuMetalPrice price(String valCode, String ratePerUnit) {
        return new NbuMetalPrice(PRICE_DATE, valCode, null, null, null,
                new BigDecimal(ratePerUnit), 1, null);
    }

    private static GoldAccount gold(String name, String weight) {
        return new GoldAccount(name, new BigDecimal(weight), Currency.USD, PRICE_DATE.minusMonths(1));
    }

    private static SilverAccount silver(String name, String weight) {
        return new SilverAccount(name, new BigDecimal(weight), Currency.USD, PRICE_DATE.minusMonths(1));
    }

    private static MetalPurchaseAggregateDto purchase(MetalType metalType, Currency currency,
                                                      String weight, String value) {
        return new MetalPurchaseAggregateDto(metalType, currency, new BigDecimal(weight), new BigDecimal(value));
    }

    private static UserMetalPrice userPrice(MetalType metalType, String pricePerGram,
                                            Currency currency, LocalDate entryDate) {
        return new UserMetalPrice(metalType, new BigDecimal(pricePerGram), currency, entryDate);
    }

    private void mockRates(String usd, String eur) {
        Map<String, BigDecimal> rates = new java.util.HashMap<>();
        if (usd != null) {
            rates.put("USD", new BigDecimal(usd));
        }
        if (eur != null) {
            rates.put("EUR", new BigDecimal(eur));
        }
        lenient().when(exchangeRateProviderService.getEffectiveRatesForDate(any())).thenReturn(rates);
    }

    @Test
    @DisplayName("Same-currency purchases are valued as-is: no conversion, gain/loss in the price currency")
    void sameCurrencyPurchasesNeedNoConversion() {
        when(preciousMetalAccountService.getAllAccounts())
                .thenReturn(List.of(gold("Gold Bullion Vault", "60.000")));
        when(nbuMetalPriceService.getLatestPrices()).thenReturn(List.of(price("XAU", XAU_PER_OUNCE)));
        mockRates("41.5", null);
        when(userMetalPriceService.getLatestPrices()).thenReturn(List.of(
                userPrice(MetalType.GOLD, "100.0000", Currency.USD, LocalDate.of(2026, 12, 10))));
        when(preciousMetalAccountService.aggregatePurchasesByMetalAndCurrency()).thenReturn(List.of(
                purchase(MetalType.GOLD, Currency.USD, "70.000", "4650.00")));

        List<MetalPerformanceUserDto> performance = service.getMetalPerformanceWithUserPrices();

        assertThat(performance).hasSize(1);
        MetalPerformanceUserDto goldRow = performance.get(0);
        assertThat(goldRow.metalType()).isEqualTo(MetalType.GOLD);
        assertThat(goldRow.priceCurrency()).isEqualTo(Currency.USD);
        assertThat(goldRow.pricePerGram()).isEqualByComparingTo("100.0000");
        assertThat(goldRow.priceEntryDate()).isEqualTo(LocalDate.of(2026, 12, 10));

        // avg = 4,650.00 USD / 70 g = 66.4286 USD/g (no conversion: same currency)
        // basis = 66.4286 x 60 g = 3,985.72 USD
        // value = 60 g x 100 USD/g = 6,000.00 USD -> gain +2,014.28 (+50.54%)
        assertThat(goldRow.avgPurchasePricePerGram()).isEqualByComparingTo("66.4286");
        assertThat(goldRow.costBasis()).isEqualByComparingTo("3985.72");
        assertThat(goldRow.currentValue()).isEqualByComparingTo("6000.00");
        assertThat(goldRow.unrealizedGainLoss()).isEqualByComparingTo("2014.28");
        assertThat(goldRow.unrealizedGainLossPercent()).isEqualByComparingTo("50.54");
        assertThat(goldRow.costConverted()).isFalse();
    }

    @Test
    @DisplayName("Foreign-currency purchases are converted into the price currency at the current NBU rate")
    void foreignCurrencyPurchasesAreConvertedIntoThePriceCurrency() {
        // 20 g held; 10 g purchased for 500 USD + 10 g for 20,000 UAH;
        // the user prices gold in EUR (USD 41.5, EUR 45.0 UAH).
        when(preciousMetalAccountService.getAllAccounts())
                .thenReturn(List.of(gold("Gold Bars", "20.000")));
        when(nbuMetalPriceService.getLatestPrices()).thenReturn(List.of(price("XAU", XAU_PER_OUNCE)));
        mockRates("41.5", "45.0");
        when(userMetalPriceService.getLatestPrices()).thenReturn(List.of(
                userPrice(MetalType.GOLD, "50.0000", Currency.EUR, LocalDate.of(2026, 12, 10))));
        when(preciousMetalAccountService.aggregatePurchasesByMetalAndCurrency()).thenReturn(List.of(
                purchase(MetalType.GOLD, Currency.USD, "10.000", "500.00"),
                purchase(MetalType.GOLD, Currency.UAH, "10.000", "20000.00")));

        List<MetalPerformanceUserDto> performance = service.getMetalPerformanceWithUserPrices();

        assertThat(performance).hasSize(1);
        MetalPerformanceUserDto goldRow = performance.get(0);
        assertThat(goldRow.priceCurrency()).isEqualTo(Currency.EUR);
        // avg = (500 USD x 41.5 / 45 + 20,000 UAH / 45) / 20 g = 45.2778 EUR/g
        // basis = 45.2778 x 20 g = 905.56 EUR; value = 20 g x 50 EUR/g = 1,000.00 EUR
        // -> gain +94.44 EUR (+10.43%)
        assertThat(goldRow.avgPurchasePricePerGram()).isEqualByComparingTo("45.2778");
        assertThat(goldRow.costBasis()).isEqualByComparingTo("905.56");
        assertThat(goldRow.currentValue()).isEqualByComparingTo("1000.00");
        assertThat(goldRow.unrealizedGainLoss()).isEqualByComparingTo("94.44");
        assertThat(goldRow.unrealizedGainLossPercent()).isEqualByComparingTo("10.43");
        assertThat(goldRow.costConverted()).isTrue();
    }

    @Test
    @DisplayName("A held metal without a user price keeps its weight and asks for a price")
    void heldMetalWithoutUserPriceRowHasNoValuation() {
        when(preciousMetalAccountService.getAllAccounts())
                .thenReturn(List.of(gold("Gold Bullion Vault", "60.000"),
                        silver("Silver Collection", "500.000")));
        when(nbuMetalPriceService.getLatestPrices()).thenReturn(List.of(
                price("XAU", XAU_PER_OUNCE),
                price("XAG", XAG_PER_OUNCE)));
        mockRates("41.5", null);
        // Only gold was priced by the user so far.
        when(userMetalPriceService.getLatestPrices()).thenReturn(List.of(
                userPrice(MetalType.GOLD, "100.0000", Currency.USD, LocalDate.of(2026, 12, 10))));
        when(preciousMetalAccountService.aggregatePurchasesByMetalAndCurrency()).thenReturn(List.of());

        List<MetalPerformanceUserDto> performance = service.getMetalPerformanceWithUserPrices();

        assertThat(performance).hasSize(2);

        MetalPerformanceUserDto goldRow = performance.get(0);
        assertThat(goldRow.pricePerGram()).isEqualByComparingTo("100.0000");
        assertThat(goldRow.currentValue()).isEqualByComparingTo("6000.00");

        MetalPerformanceUserDto silverRow = performance.get(1);
        assertThat(silverRow.metalType()).isEqualTo(MetalType.SILVER);
        assertThat(silverRow.totalWeightGrams()).isEqualByComparingTo("500.000");
        assertThat(silverRow.priceCurrency()).isNull();
        assertThat(silverRow.pricePerGram()).isNull();
        assertThat(silverRow.avgPurchasePricePerGram()).isNull();
        assertThat(silverRow.costBasis()).isNull();
        assertThat(silverRow.currentValue()).isNull();
        assertThat(silverRow.unrealizedGainLoss()).isNull();
        assertThat(silverRow.unrealizedGainLossPercent()).isNull();
        assertThat(silverRow.costConverted()).isFalse();
    }

    @Test
    @DisplayName("No user prices at all - every held metal becomes a 'please enter a price' row")
    void noUserPricesYieldRowsWithoutValuation() {
        when(preciousMetalAccountService.getAllAccounts())
                .thenReturn(List.of(gold("Gold Bullion Vault", "60.000")));
        when(nbuMetalPriceService.getLatestPrices()).thenReturn(List.of(price("XAU", XAU_PER_OUNCE)));
        mockRates("41.5", null);
        when(userMetalPriceService.getLatestPrices()).thenReturn(List.of());
        when(preciousMetalAccountService.aggregatePurchasesByMetalAndCurrency()).thenReturn(List.of());

        List<MetalPerformanceUserDto> performance = service.getMetalPerformanceWithUserPrices();

        assertThat(performance).hasSize(1);
        MetalPerformanceUserDto goldRow = performance.get(0);
        assertThat(goldRow.totalWeightGrams()).isEqualByComparingTo("60.000");
        assertThat(goldRow.pricePerGram()).isNull();
        assertThat(goldRow.currentValue()).isNull();
        assertThat(goldRow.unrealizedGainLoss()).isNull();
    }

    @Test
    @DisplayName("No metal accounts - no user-price performance rows")
    void noMetalAccountsYieldNoRows() {
        when(preciousMetalAccountService.getAllAccounts()).thenReturn(List.of());
        lenient().when(nbuMetalPriceService.getLatestPrices()).thenReturn(List.of());
        lenient().when(userMetalPriceService.getLatestPrices()).thenReturn(List.of());

        assertThat(service.getMetalPerformanceWithUserPrices()).isEmpty();
    }

    @Test
    @DisplayName("Missing exchange rates leave the converted cost basis unknown instead of misleading")
    void missingRatesLeaveConvertedCostUnknown() {
        // Silver priced in USD while its purchases were recorded in UAH and
        // the UAH/USD cross rate is unavailable.
        when(preciousMetalAccountService.getAllAccounts())
                .thenReturn(List.of(silver("Silver Collection", "500.000")));
        when(nbuMetalPriceService.getLatestPrices()).thenReturn(List.of(price("XAG", XAG_PER_OUNCE)));
        when(exchangeRateProviderService.getEffectiveRatesForDate(any()))
                .thenThrow(new IllegalStateException("Unable to retrieve valid exchange rates from NBU"));
        when(userMetalPriceService.getLatestPrices()).thenReturn(List.of(
                userPrice(MetalType.SILVER, "1.2500", Currency.USD, LocalDate.of(2026, 12, 10))));
        when(preciousMetalAccountService.aggregatePurchasesByMetalAndCurrency()).thenReturn(List.of(
                purchase(MetalType.SILVER, Currency.UAH, "500.000", "400000.00")));

        List<MetalPerformanceUserDto> performance = service.getMetalPerformanceWithUserPrices();

        assertThat(performance).hasSize(1);
        MetalPerformanceUserDto silverRow = performance.get(0);
        // The user-price valuation stays available (weight x own price).
        assertThat(silverRow.priceCurrency()).isEqualTo(Currency.USD);
        assertThat(silverRow.currentValue()).isEqualByComparingTo("625.00");
        // ... but the converted cost basis cannot be computed.
        assertThat(silverRow.avgPurchasePricePerGram()).isNull();
        assertThat(silverRow.costBasis()).isNull();
        assertThat(silverRow.unrealizedGainLoss()).isNull();
        assertThat(silverRow.unrealizedGainLossPercent()).isNull();
    }
}
