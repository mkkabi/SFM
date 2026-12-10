package com.dnu.sfm.service.impl;

import com.dnu.sfm.dto.MetalPerformanceDto;
import com.dnu.sfm.dto.MetalPurchaseAggregateDto;
import com.dnu.sfm.model.Currency;
import com.dnu.sfm.model.GoldAccount;
import com.dnu.sfm.model.MetalType;
import com.dnu.sfm.model.NbuMetalPrice;
import com.dnu.sfm.model.SilverAccount;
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
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

/**
 * Verifies the "Metal Performance" computation for the home screen: the
 * average purchase price per gram of the currently held metal (average cost
 * method over the recorded ADD movements, foreign-currency purchases converted
 * at the current NBU exchange rate), the cost basis of the held grams and the
 * unrealized gain/loss of the current NBU valuation over that basis, in UAH
 * and in percent.
 */
@ExtendWith(MockitoExtension.class)
class PortfolioValuationServiceImplMetalPerformanceTest {

    private static final LocalDate PRICE_DATE = LocalDate.of(2026, 12, 6);

    /** XAU 168,092.68 UAH/oz = 5,404.3052 UAH/g; XAG 2,084.16 UAH/oz = 67.0073 UAH/g. */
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

    private void mockUsdRate(String rate) {
        when(exchangeRateProviderService.getEffectiveRatesForDate(any()))
                .thenReturn(Map.of("USD", new BigDecimal(rate)));
    }

    @Test
    @DisplayName("Average cost, cost basis and unrealized gain/loss are computed per metal (gain and loss)")
    void computesAverageCostAndUnrealizedGainLoss() {
        // Held 60 g of gold; 70 g were purchased in USD (a 10 g withdrawal is
        // not part of the purchase aggregates and must not distort the price).
        when(preciousMetalAccountService.getAllAccounts())
                .thenReturn(List.of(gold("Gold Bullion Vault", "60.000"),
                        silver("Silver Collection", "500.000")));
        when(nbuMetalPriceService.getLatestPrices()).thenReturn(List.of(
                price("XAU", XAU_PER_OUNCE),
                price("XAG", XAG_PER_OUNCE)));
        mockUsdRate("41.5");
        when(preciousMetalAccountService.aggregatePurchasesByMetalAndCurrency()).thenReturn(List.of(
                purchase(MetalType.GOLD, Currency.USD, "70.000", "4650.00"),
                purchase(MetalType.SILVER, Currency.UAH, "500.000", "400000.00")));

        List<MetalPerformanceDto> performance = service.getMetalPerformance();

        assertThat(performance).hasSize(2);

        // avg = 4,650.00 USD x 41.5 / 70 g = 2,756.7857 UAH/g
        // basis = 2,756.7857 x 60 g = 165,407.14 UAH
        // value = 60 g x 5,404.3052 UAH/g = 324,258.31 UAH -> gain +158,851.17 (+96.04%)
        MetalPerformanceDto goldRow = performance.get(0);
        assertThat(goldRow.metalType()).isEqualTo(MetalType.GOLD);
        assertThat(goldRow.valCode()).isEqualTo("XAU");
        assertThat(goldRow.totalWeightGrams()).isEqualByComparingTo("60.000");
        assertThat(goldRow.avgPurchasePricePerGramUah()).isEqualByComparingTo("2756.7857");
        assertThat(goldRow.costBasisUah()).isEqualByComparingTo("165407.14");
        assertThat(goldRow.currentValueUah()).isEqualByComparingTo("324258.31");
        assertThat(goldRow.unrealizedGainLossUah()).isEqualByComparingTo("158851.17");
        assertThat(goldRow.unrealizedGainLossUah().signum()).isPositive();
        assertThat(goldRow.unrealizedGainLossPercent()).isEqualByComparingTo("96.04");

        // avg = 800.0000 UAH/g, basis = 400,000.00 UAH
        // value = 500 g x 67.0073 UAH/g = 33,503.65 UAH -> loss -366,496.35 (-91.62%)
        MetalPerformanceDto silverRow = performance.get(1);
        assertThat(silverRow.metalType()).isEqualTo(MetalType.SILVER);
        assertThat(silverRow.valCode()).isEqualTo("XAG");
        assertThat(silverRow.avgPurchasePricePerGramUah()).isEqualByComparingTo("800.0000");
        assertThat(silverRow.costBasisUah()).isEqualByComparingTo("400000.00");
        assertThat(silverRow.currentValueUah()).isEqualByComparingTo("33503.65");
        assertThat(silverRow.unrealizedGainLossUah()).isEqualByComparingTo("-366496.35");
        assertThat(silverRow.unrealizedGainLossUah().signum()).isNegative();
        assertThat(silverRow.unrealizedGainLossPercent()).isEqualByComparingTo("-91.62");
    }

    @Test
    @DisplayName("Purchases recorded in different account currencies are converted to UAH before averaging")
    void foreignCurrencyPurchasesAreConvertedAtCurrentRate() {
        // 10 g purchased for 500 USD + 10 g purchased for 20,000 UAH; 20 g held.
        when(preciousMetalAccountService.getAllAccounts())
                .thenReturn(List.of(gold("Gold Bars", "20.000")));
        when(nbuMetalPriceService.getLatestPrices()).thenReturn(List.of(price("XAU", XAU_PER_OUNCE)));
        mockUsdRate("41.5");
        when(preciousMetalAccountService.aggregatePurchasesByMetalAndCurrency()).thenReturn(List.of(
                purchase(MetalType.GOLD, Currency.USD, "10.000", "500.00"),
                purchase(MetalType.GOLD, Currency.UAH, "10.000", "20000.00")));

        List<MetalPerformanceDto> performance = service.getMetalPerformance();

        assertThat(performance).hasSize(1);
        MetalPerformanceDto goldRow = performance.get(0);
        // avg = (500 USD x 41.5 + 20,000 UAH) / 20 g = 2,037.5000 UAH/g
        assertThat(goldRow.avgPurchasePricePerGramUah()).isEqualByComparingTo("2037.5000");
        assertThat(goldRow.costBasisUah()).isEqualByComparingTo("40750.00");
        assertThat(goldRow.currentValueUah()).isEqualByComparingTo("108086.10");
        assertThat(goldRow.unrealizedGainLossUah()).isEqualByComparingTo("67336.10");
        assertThat(goldRow.unrealizedGainLossPercent()).isEqualByComparingTo("165.24");
    }

    @Test
    @DisplayName("A missing NBU price keeps the cost figures but leaves the gain/loss unknown")
    void missingNbuPriceKeepsCostButNullsGain() {
        when(preciousMetalAccountService.getAllAccounts())
                .thenReturn(List.of(gold("Gold Bullion Vault", "60.000")));
        when(nbuMetalPriceService.getLatestPrices()).thenReturn(List.of()); // NBU API not ingested yet
        mockUsdRate("41.5");
        when(preciousMetalAccountService.aggregatePurchasesByMetalAndCurrency()).thenReturn(List.of(
                purchase(MetalType.GOLD, Currency.USD, "70.000", "4650.00")));

        List<MetalPerformanceDto> performance = service.getMetalPerformance();

        assertThat(performance).hasSize(1);
        MetalPerformanceDto goldRow = performance.get(0);
        assertThat(goldRow.avgPurchasePricePerGramUah()).isEqualByComparingTo("2756.7857");
        assertThat(goldRow.costBasisUah()).isEqualByComparingTo("165407.14");
        assertThat(goldRow.currentValueUah()).isNull();
        assertThat(goldRow.unrealizedGainLossUah()).isNull();
        assertThat(goldRow.unrealizedGainLossPercent()).isNull();
    }

    @Test
    @DisplayName("Unavailable exchange rates leave the cost figures unknown instead of misleading")
    void missingExchangeRatesLeaveCostUnknown() {
        when(preciousMetalAccountService.getAllAccounts())
                .thenReturn(List.of(gold("Gold Bullion Vault", "60.000")));
        when(nbuMetalPriceService.getLatestPrices()).thenReturn(List.of(price("XAU", XAU_PER_OUNCE)));
        when(exchangeRateProviderService.getEffectiveRatesForDate(any()))
                .thenThrow(new IllegalStateException("Unable to retrieve valid exchange rates from NBU"));
        when(preciousMetalAccountService.aggregatePurchasesByMetalAndCurrency()).thenReturn(List.of(
                purchase(MetalType.GOLD, Currency.USD, "70.000", "4650.00")));

        List<MetalPerformanceDto> performance = service.getMetalPerformance();

        assertThat(performance).hasSize(1);
        MetalPerformanceDto goldRow = performance.get(0);
        assertThat(goldRow.avgPurchasePricePerGramUah()).isNull();
        assertThat(goldRow.costBasisUah()).isNull();
        assertThat(goldRow.currentValueUah()).isEqualByComparingTo("324258.31");
        assertThat(goldRow.unrealizedGainLossUah()).isNull();
        assertThat(goldRow.unrealizedGainLossPercent()).isNull();
    }

    @Test
    @DisplayName("Fully withdrawn metal (zero weight) is skipped; held metals stay listed")
    void zeroWeightHoldingsAreSkipped() {
        when(preciousMetalAccountService.getAllAccounts())
                .thenReturn(List.of(gold("Gold Bullion Vault", "60.000"),
                        silver("Empty Silver Account", "0.000")));
        when(nbuMetalPriceService.getLatestPrices()).thenReturn(List.of()); // no prices at all
        mockUsdRate("41.5");
        when(preciousMetalAccountService.aggregatePurchasesByMetalAndCurrency()).thenReturn(List.of(
                purchase(MetalType.GOLD, Currency.USD, "70.000", "4650.00")));

        List<MetalPerformanceDto> performance = service.getMetalPerformance();

        assertThat(performance).hasSize(1);
        assertThat(performance.get(0).metalType()).isEqualTo(MetalType.GOLD);
        assertThat(performance.get(0).totalWeightGrams()).isEqualByComparingTo("60.000");
    }

    @Test
    @DisplayName("No precious metal accounts - no performance rows")
    void noMetalAccountsYieldNoPerformance() {
        when(preciousMetalAccountService.getAllAccounts()).thenReturn(List.of());
        lenient().when(nbuMetalPriceService.getLatestPrices()).thenReturn(List.of());

        assertThat(service.getMetalPerformance()).isEmpty();
    }

    @Test
    @DisplayName("Metals whose purchases were never registered keep their current value without cost figures")
    void heldMetalWithoutPurchaseRecordsHasNoCostFigures() {
        // Weight is held but no ADD movement exists (e.g. legacy data) - the
        // average cost is unknown, yet the NBU valuation stays available.
        when(preciousMetalAccountService.getAllAccounts())
                .thenReturn(List.of(gold("Gold Bullion Vault", "60.000")));
        when(nbuMetalPriceService.getLatestPrices()).thenReturn(List.of(price("XAU", XAU_PER_OUNCE)));
        mockUsdRate("41.5");
        when(preciousMetalAccountService.aggregatePurchasesByMetalAndCurrency()).thenReturn(List.of());

        List<MetalPerformanceDto> performance = service.getMetalPerformance();

        assertThat(performance).hasSize(1);
        MetalPerformanceDto goldRow = performance.get(0);
        assertThat(goldRow.avgPurchasePricePerGramUah()).isNull();
        assertThat(goldRow.costBasisUah()).isNull();
        assertThat(goldRow.currentValueUah()).isEqualByComparingTo("324258.31");
        assertThat(goldRow.unrealizedGainLossUah()).isNull();
        assertThat(goldRow.unrealizedGainLossPercent()).isNull();
    }
}
