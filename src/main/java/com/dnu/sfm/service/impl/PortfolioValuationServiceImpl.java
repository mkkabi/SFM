package com.dnu.sfm.service.impl;

import com.dnu.sfm.dto.MetalHoldingsDto;
import com.dnu.sfm.dto.PortfolioSummaryDto;
import com.dnu.sfm.model.Account;
import com.dnu.sfm.model.Currency;
import com.dnu.sfm.model.MetalType;
import com.dnu.sfm.model.NbuMetalPrice;
import com.dnu.sfm.model.PreciousMetalAccount;
import com.dnu.sfm.service.AccountService;
import com.dnu.sfm.service.ExchangeRateProviderService;
import com.dnu.sfm.service.NbuMetalPriceService;
import com.dnu.sfm.service.PortfolioValuationService;
import com.dnu.sfm.service.PreciousMetalAccountService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Default implementation: aggregates account principal per currency and values
 * the portfolio in UAH at the current NBU exchange rate; additionally sums the
 * metal weight per precious metal type and values it at the current NBU
 * accounting price per gram.
 */
@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class PortfolioValuationServiceImpl implements PortfolioValuationService {

    private static final int UAH_SCALE = 2;

    /** Weight scale of the aggregated metal holding (milligram precision). */
    private static final int GRAM_SCALE = 3;

    private final AccountService accountService;
    private final ExchangeRateProviderService exchangeRateProviderService;
    private final PreciousMetalAccountService preciousMetalAccountService;
    private final NbuMetalPriceService nbuMetalPriceService;

    @Override
    public PortfolioSummaryDto getPortfolioSummary() {
        List<Account> accounts = accountService.getAllAccounts();

        // Principal per currency, initialized with every currency of the Currency
        // enum so the view can render a complete breakdown. Deposit interest is
        // deliberately excluded: it is stored in DepositAccount.accruedInterest
        // and never part of Account.balance.
        Map<Currency, BigDecimal> balancesByCurrency = new EnumMap<>(Currency.class);
        for (Currency currency : Currency.values()) {
            balancesByCurrency.put(currency, BigDecimal.ZERO);
        }
        for (Account account : accounts) {
            if (account.getCurrency() == null || account.getBalance() == null) {
                continue;
            }
            balancesByCurrency.merge(account.getCurrency(), account.getBalance(), BigDecimal::add);
        }

        Map<Currency, BigDecimal> ratesToUah = new EnumMap<>(Currency.class);
        ratesToUah.put(Currency.UAH, BigDecimal.ONE);
        BigDecimal totalInUah = null;

        try {
            LocalDate today = LocalDate.now();
            Map<String, BigDecimal> effectiveRates = exchangeRateProviderService.getEffectiveRatesForDate(today);

            // The provider guarantees a rate for every enum currency or throws,
            // so a missing entry only means the API contract changed - treat it
            // as "cannot value the portfolio" rather than skipping the currency.
            BigDecimal sum = BigDecimal.ZERO;
            boolean allCurrenciesValued = true;
            for (Currency currency : Currency.values()) {
                BigDecimal rate;
                if (currency == Currency.UAH) {
                    rate = BigDecimal.ONE;
                } else {
                    rate = effectiveRates.get(currency.name());
                }
                if (rate == null) {
                    allCurrenciesValued = false;
                    break;
                }
                ratesToUah.put(currency, rate);
                sum = sum.add(balancesByCurrency.get(currency).multiply(rate));
            }

            if (allCurrenciesValued) {
                totalInUah = sum.setScale(UAH_SCALE, RoundingMode.HALF_UP);
            } else {
                log.warn("NBU rates are missing for at least one portfolio currency - total in UAH not available");
            }
        } catch (Exception ex) {
            log.warn("Could not value portfolio at current NBU rates: {}", ex.getMessage());
        }

        return new PortfolioSummaryDto(
                balancesByCurrency,
                ratesToUah,
                totalInUah,
                LocalDate.now(),
                accounts.size()
        );
    }

    @Override
    public List<MetalHoldingsDto> getMetalHoldings() {
        // Total weight per metal over all precious metal accounts; the map key
        // set doubles as "at least one account of that metal exists".
        Map<MetalType, BigDecimal> weightsByMetal = new EnumMap<>(MetalType.class);
        for (PreciousMetalAccount account : preciousMetalAccountService.getAllAccounts()) {
            if (account == null || account.getMetalType() == null) {
                continue;
            }
            BigDecimal weight = account.getTotalWeightGrams() != null
                    ? account.getTotalWeightGrams()
                    : BigDecimal.ZERO;
            weightsByMetal.merge(account.getMetalType(), weight, BigDecimal::add);
        }
        if (weightsByMetal.isEmpty()) {
            return List.of();
        }

        // Latest stored NBU price of every banking metal, keyed by val code.
        // Served from the local store so the home page never depends on the
        // remote API being up (the controller refreshes it before rendering).
        Map<String, NbuMetalPrice> priceByValCode = new HashMap<>();
        try {
            for (NbuMetalPrice price : nbuMetalPriceService.getLatestPrices()) {
                if (price != null && price.getValCode() != null) {
                    priceByValCode.putIfAbsent(price.getValCode().trim().toUpperCase(), price);
                }
            }
        } catch (Exception ex) {
            log.warn("Could not load NBU metal prices for the holdings valuation: {}", ex.getMessage());
        }

        // One row per metal type that has accounts, gold first (MetalType order).
        List<MetalHoldingsDto> holdings = new ArrayList<>();
        for (MetalType metalType : MetalType.values()) {
            if (!weightsByMetal.containsKey(metalType)) {
                continue;
            }
            BigDecimal weight = weightsByMetal.get(metalType).setScale(GRAM_SCALE, RoundingMode.HALF_UP);

            String valCode = nbuValCode(metalType);
            NbuMetalPrice price = priceByValCode.get(valCode);
            BigDecimal pricePerGram = price != null ? price.getRatePerGram() : null;
            BigDecimal valueInUah = pricePerGram != null
                    ? weight.multiply(pricePerGram).setScale(UAH_SCALE, RoundingMode.HALF_UP)
                    : null;

            holdings.add(new MetalHoldingsDto(
                    metalType,
                    valCode,
                    weight,
                    pricePerGram,
                    valueInUah,
                    price != null ? price.getPriceDate() : null
            ));
        }
        return holdings;
    }

    /**
     * The NBU banking-metal symbol code a {@link MetalType} is quoted under:
     * XAU for gold, XAG for silver.
     */
    private static String nbuValCode(MetalType metalType) {
        return switch (metalType) {
            case GOLD -> "XAU";
            case SILVER -> "XAG";
        };
    }
}
