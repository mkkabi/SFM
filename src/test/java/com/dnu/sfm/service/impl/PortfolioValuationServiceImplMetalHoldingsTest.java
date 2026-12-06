package com.dnu.sfm.service.impl;

import com.dnu.sfm.dto.MetalHoldingsDto;
import com.dnu.sfm.model.Currency;
import com.dnu.sfm.model.GoldAccount;
import com.dnu.sfm.model.MetalType;
import com.dnu.sfm.model.NbuMetalPrice;
import com.dnu.sfm.model.PreciousMetalAccount;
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

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

/**
 * Verifies the metal holdings aggregation for the "Balances by Currency"
 * section of the home screen: weights summed per metal type over all precious
 * metal accounts and valued in UAH at the latest stored NBU accounting price
 * per gram; metals without a stored price stay listed with a null valuation.
 */
@ExtendWith(MockitoExtension.class)
class PortfolioValuationServiceImplMetalHoldingsTest {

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

    @Test
    @DisplayName("Weights are summed per metal and valued at the NBU price per gram")
    void sumsWeightsPerMetalAndValuesThem() {
        PreciousMetalAccount vault = gold("Gold Bullion Vault", "50.000");
        PreciousMetalAccount coins = gold("Gold Coins", "25.000");
        PreciousMetalAccount silverCollection = silver("Silver Collection", "500.000");
        when(preciousMetalAccountService.getAllAccounts())
                .thenReturn(List.of(vault, coins, silverCollection));
        lenient().when(nbuMetalPriceService.getLatestPrices()).thenReturn(List.of(
                price("XAU", "168092.68"),   // 5,404.3052 UAH/g
                price("XAG", "2084.16")));   // 67.0073 UAH/g

        List<MetalHoldingsDto> holdings = service.getMetalHoldings();

        assertThat(holdings).hasSize(2);

        MetalHoldingsDto goldRow = holdings.get(0);
        assertThat(goldRow.metalType()).isEqualTo(MetalType.GOLD);
        assertThat(goldRow.valCode()).isEqualTo("XAU");
        assertThat(goldRow.totalWeightGrams()).isEqualByComparingTo("75.000");
        assertThat(goldRow.pricePerGramUah()).isEqualByComparingTo("5404.3052");
        assertThat(goldRow.valueInUah()).isEqualByComparingTo("405322.89");
        assertThat(goldRow.priceDate()).isEqualTo(PRICE_DATE);

        MetalHoldingsDto silverRow = holdings.get(1);
        assertThat(silverRow.metalType()).isEqualTo(MetalType.SILVER);
        assertThat(silverRow.valCode()).isEqualTo("XAG");
        assertThat(silverRow.totalWeightGrams()).isEqualByComparingTo("500.000");
        assertThat(silverRow.valueInUah()).isEqualByComparingTo("33503.65");
    }

    @Test
    @DisplayName("A metal without a stored NBU price is listed with a null valuation")
    void metalWithoutPriceStaysListedWithoutValue() {
        when(preciousMetalAccountService.getAllAccounts())
                .thenReturn(List.of(gold("Gold Bullion Vault", "50.000")));
        when(nbuMetalPriceService.getLatestPrices()).thenReturn(List.of()); // NBU API not ingested yet

        List<MetalHoldingsDto> holdings = service.getMetalHoldings();

        assertThat(holdings).hasSize(1);
        assertThat(holdings.get(0).valCode()).isEqualTo("XAU");
        assertThat(holdings.get(0).totalWeightGrams()).isEqualByComparingTo("50.000");
        assertThat(holdings.get(0).pricePerGramUah()).isNull();
        assertThat(holdings.get(0).valueInUah()).isNull();
        assertThat(holdings.get(0).priceDate()).isNull();
    }

    @Test
    @DisplayName("An account with zero weight still produces a zero-valued row")
    void zeroWeightAccountProducesZeroRow() {
        when(preciousMetalAccountService.getAllAccounts())
                .thenReturn(List.of(silver("Empty Silver Account", "0.000")));
        lenient().when(nbuMetalPriceService.getLatestPrices()).thenReturn(List.of());

        List<MetalHoldingsDto> holdings = service.getMetalHoldings();

        assertThat(holdings).hasSize(1);
        assertThat(holdings.get(0).totalWeightGrams()).isEqualByComparingTo("0.000");
    }

    @Test
    @DisplayName("No precious metal accounts - no holdings at all")
    void noMetalAccountsYieldNoHoldings() {
        when(preciousMetalAccountService.getAllAccounts()).thenReturn(List.of());
        lenient().when(nbuMetalPriceService.getLatestPrices()).thenReturn(List.of());

        assertThat(service.getMetalHoldings()).isEmpty();
    }
}
