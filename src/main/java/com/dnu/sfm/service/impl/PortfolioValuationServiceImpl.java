package com.dnu.sfm.service.impl;

import com.dnu.sfm.dto.MetalHoldingsDto;
import com.dnu.sfm.dto.PortfolioAllocationDto;
import com.dnu.sfm.dto.PortfolioSummaryDto;
import com.dnu.sfm.model.Account;
import com.dnu.sfm.model.Currency;
import com.dnu.sfm.model.DepositAccount;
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
        // and never part of Account.balance. Precious metal accounts are excluded
        // as well: their recorded balance reflects the purchase-time prices, so
        // counting them here would double count the metals once they are valued
        // at the current NBU accounting prices below.
        Map<Currency, BigDecimal> balancesByCurrency = new EnumMap<>(Currency.class);
        for (Currency currency : Currency.values()) {
            balancesByCurrency.put(currency, BigDecimal.ZERO);
        }
        for (Account account : accounts) {
            if (account instanceof PreciousMetalAccount) {
                continue;
            }
            if (account.getCurrency() == null || account.getBalance() == null) {
                continue;
            }
            balancesByCurrency.merge(account.getCurrency(), account.getBalance(), BigDecimal::add);
        }

        Map<Currency, BigDecimal> ratesToUah = new EnumMap<>(Currency.class);
        ratesToUah.put(Currency.UAH, BigDecimal.ONE);

        // Money part of the portfolio in UAH (null when a fiat rate is missing).
        BigDecimal fiatInUah = null;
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
                fiatInUah = sum.setScale(UAH_SCALE, RoundingMode.HALF_UP);
            } else {
                log.warn("NBU rates are missing for at least one portfolio currency - total in UAH not available");
            }
        } catch (Exception ex) {
            log.warn("Could not value portfolio at current NBU rates: {}", ex.getMessage());
        }

        // Metal part of the portfolio: weight held per metal type valued at the
        // current NBU accounting price per gram (null when a held metal - one
        // with a positive weight - has no stored price).
        BigDecimal metalValueInUah = currentMetalValueInUah();

        // Grand total only when BOTH parts can be valued at the current official
        // NBU rates; otherwise the total stays hidden (same all-or-nothing rule
        // the money-only valuation followed before).
        BigDecimal totalInUah = fiatInUah != null && metalValueInUah != null
                ? fiatInUah.add(metalValueInUah).setScale(UAH_SCALE, RoundingMode.HALF_UP)
                : null;

        return new PortfolioSummaryDto(
                balancesByCurrency,
                ratesToUah,
                totalInUah,
                metalValueInUah,
                LocalDate.now(),
                accounts.size()
        );
    }

    @Override
    public PortfolioAllocationDto getPortfolioAllocation() {
        List<Account> accounts = accountService.getAllAccounts();

        // Principal per account class and currency, initialized with every
        // currency of the Currency enum so the chart always receives a complete
        // per-currency breakdown. Precious metal accounts are skipped: their
        // weight is valued at the current NBU accounting prices below instead
        // of the recorded purchase-time balances. Deposit interest is excluded
        // as well (it lives in DepositAccount.accruedInterest, never in
        // Account.balance).
        Map<Currency, BigDecimal> cashByCurrency = new EnumMap<>(Currency.class);
        Map<Currency, BigDecimal> depositsByCurrency = new EnumMap<>(Currency.class);
        for (Currency currency : Currency.values()) {
            cashByCurrency.put(currency, BigDecimal.ZERO);
            depositsByCurrency.put(currency, BigDecimal.ZERO);
        }
        for (Account account : accounts) {
            if (account instanceof PreciousMetalAccount
                    || account.getCurrency() == null
                    || account.getBalance() == null) {
                continue;
            }
            Map<Currency, BigDecimal> target =
                    account instanceof DepositAccount ? depositsByCurrency : cashByCurrency;
            target.merge(account.getCurrency(), account.getBalance(), BigDecimal::add);
        }

        Map<Currency, BigDecimal> ratesToUah = new EnumMap<>(Currency.class);
        ratesToUah.put(Currency.UAH, BigDecimal.ONE);

        // Convert every part to UAH at the current NBU rates; stays null when
        // the rates are unavailable so the chart can show its "unavailable"
        // state instead of a misleading partial breakdown.
        BigDecimal cashInUah = null;
        BigDecimal depositsInUah = null;
        Map<Currency, BigDecimal> byCurrencyInUah = null;
        try {
            LocalDate today = LocalDate.now();
            Map<String, BigDecimal> effectiveRates = exchangeRateProviderService.getEffectiveRatesForDate(today);

            // The provider guarantees a rate for every enum currency or throws,
            // so a missing entry only means the API contract changed - treat it
            // as "cannot value the portfolio" rather than skipping the currency.
            BigDecimal cashSum = BigDecimal.ZERO;
            BigDecimal depositSum = BigDecimal.ZERO;
            Map<Currency, BigDecimal> converted = new EnumMap<>(Currency.class);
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
                BigDecimal cashPart = cashByCurrency.get(currency)
                        .multiply(rate).setScale(UAH_SCALE, RoundingMode.HALF_UP);
                BigDecimal depositPart = depositsByCurrency.get(currency)
                        .multiply(rate).setScale(UAH_SCALE, RoundingMode.HALF_UP);
                converted.put(currency, cashPart.add(depositPart));
                cashSum = cashSum.add(cashPart);
                depositSum = depositSum.add(depositPart);
            }

            if (allCurrenciesValued) {
                cashInUah = cashSum.setScale(UAH_SCALE, RoundingMode.HALF_UP);
                depositsInUah = depositSum.setScale(UAH_SCALE, RoundingMode.HALF_UP);
                byCurrencyInUah = converted;
            } else {
                log.warn("NBU rates are missing for at least one portfolio currency - allocation in UAH not available");
            }
        } catch (Exception ex) {
            log.warn("Could not value portfolio allocation at current NBU rates: {}", ex.getMessage());
        }

        // Metal part of the allocation: same valuation the summary uses
        // (null when a held metal has no stored accounting price).
        BigDecimal metalValueInUah = currentMetalValueInUah();

        // Grand total only when BOTH the money and the metal parts can be
        // valued at the current official NBU rates/prices.
        BigDecimal totalInUah = cashInUah != null && depositsInUah != null && metalValueInUah != null
                ? cashInUah.add(depositsInUah).add(metalValueInUah).setScale(UAH_SCALE, RoundingMode.HALF_UP)
                : null;

        return new PortfolioAllocationDto(
                cashByCurrency,
                depositsByCurrency,
                ratesToUah,
                byCurrencyInUah,
                cashInUah,
                depositsInUah,
                metalValueInUah,
                totalInUah,
                LocalDate.now()
        );
    }

    /**
     * Current NBU value of all metal holdings in UAH, or {@code null} when the
     * accounting price of a held metal (positive weight) is not stored. Metals
     * without any account contribute nothing; accounts with zero weight never
     * block the valuation because their value is zero.
     */
    private BigDecimal currentMetalValueInUah() {
        try {
            BigDecimal metalValue = BigDecimal.ZERO;
            for (MetalHoldingsDto holding : getMetalHoldings()) {
                if (holding.totalWeightGrams() == null
                        || holding.totalWeightGrams().signum() == 0) {
                    continue;
                }
                if (holding.valueInUah() == null) {
                    log.warn("NBU accounting price is missing for held {} - total in UAH not available",
                            holding.metalType());
                    return null;
                }
                metalValue = metalValue.add(holding.valueInUah());
            }
            return metalValue;
        } catch (Exception ex) {
            log.warn("Could not value metal holdings at current NBU prices: {}", ex.getMessage());
            return null;
        }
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
