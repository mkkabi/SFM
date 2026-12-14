package com.dnu.sfm.service.impl;

import com.dnu.sfm.dto.MarketPortfolioSummaryDto;
import com.dnu.sfm.dto.MetalHoldingsDto;
import com.dnu.sfm.dto.MetalPerformanceDto;
import com.dnu.sfm.dto.MetalPerformanceUserDto;
import com.dnu.sfm.dto.MetalPurchaseAggregateDto;
import com.dnu.sfm.dto.PortfolioAllocationDto;
import com.dnu.sfm.dto.PortfolioSummaryDto;
import com.dnu.sfm.model.Account;
import com.dnu.sfm.model.Currency;
import com.dnu.sfm.model.DepositAccount;
import com.dnu.sfm.model.MarketCurrencyExchange;
import com.dnu.sfm.model.MetalType;
import com.dnu.sfm.model.NbuMetalPrice;
import com.dnu.sfm.model.PreciousMetalAccount;
import com.dnu.sfm.model.UserMetalPrice;
import com.dnu.sfm.service.AccountService;
import com.dnu.sfm.service.ExchangeRateProviderService;
import com.dnu.sfm.service.MarketCurrencyExchangeService;
import com.dnu.sfm.service.NbuMetalPriceService;
import com.dnu.sfm.service.PortfolioValuationService;
import com.dnu.sfm.service.PreciousMetalAccountService;
import com.dnu.sfm.service.UserMetalPriceService;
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
 * accounting price per gram, and computes the average purchase cost per gram
 * with the unrealized gain/loss of every held metal (average cost method).
 */
@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class PortfolioValuationServiceImpl implements PortfolioValuationService {

    private static final int UAH_SCALE = 2;

    /** Weight scale of the aggregated metal holding (milligram precision). */
    private static final int GRAM_SCALE = 3;

    /**
     * Scale of the average purchase price per gram in UAH (matches the
     * 4-decimal convention of the NBU per-gram accounting prices).
     */
    private static final int PRICE_SCALE = 4;

    /** Scale of the unrealized gain/loss percentage. */
    private static final int PERCENT_SCALE = 2;

    /**
     * Scale of the intermediate cross-rate conversion of foreign-currency
     * purchase costs into the user's price currency (far above the 4-decimal
     * price precision, so rounding never becomes visible in the results).
     */
    private static final int CONVERSION_SCALE = 10;

    private final AccountService accountService;
    private final ExchangeRateProviderService exchangeRateProviderService;
    private final PreciousMetalAccountService preciousMetalAccountService;
    private final NbuMetalPriceService nbuMetalPriceService;
    private final UserMetalPriceService userMetalPriceService;
    private final MarketCurrencyExchangeService marketCurrencyExchangeService;

    @Override
    public PortfolioSummaryDto getPortfolioSummary() {
        List<Account> accounts = accountService.getAllAccounts();

        // Principal per currency, initialized with every currency of the Currency
        // enum so the view can render a complete breakdown. Deposit interest is
        // deliberately excluded: it is not guaranteed until the maturity close
        // settles principal + net settlement interest into cash (it is computed
        // dynamically by DepositInterestCalculatorService; the
        // DepositAccount.accruedInterest column stays zero) and is never part of
        // Account.balance before that. Precious metal accounts are excluded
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
    public MarketPortfolioSummaryDto getMarketPricePortfolioSummary() {
        List<Account> accounts = accountService.getAllAccounts();

        // Principal per currency, initialized with every currency of the Currency
        // enum so the view can render a complete breakdown. The aggregation is
        // identical to getPortfolioSummary(): deposit interest is deliberately
        // excluded (it is not guaranteed until the maturity close settles the
        // payout into cash - accruedInterest stays zero and is never part of
        // Account.balance before that) and precious metal accounts are skipped,
        // because their recorded balance reflects purchase-time prices - counting
        // them here would double count the metals once they are valued at the user
        // prices below.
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

        // Market exchange rates: the latest saved quote of every currency the
        // user entered in "Settings -> Exchange Rates". A failure leaves the
        // maps empty so the block degrades to the "enter your market rates"
        // prompt instead of an error page.
        Map<Currency, BigDecimal> buyPrices = new EnumMap<>(Currency.class);
        Map<Currency, BigDecimal> sellPrices = new EnumMap<>(Currency.class);
        Map<Currency, LocalDate> rateDates = new EnumMap<>(Currency.class);
        boolean marketRatesConfigured = false;
        try {
            for (MarketCurrencyExchange rate : marketCurrencyExchangeService.getLatestRates()) {
                if (rate == null || rate.getCurrency() == null || rate.getCurrency() == Currency.UAH) {
                    continue;
                }
                Currency currency = rate.getCurrency();
                if (rate.getBuyPrice() != null) {
                    buyPrices.put(currency, rate.getBuyPrice());
                }
                if (rate.getSellPrice() != null) {
                    sellPrices.put(currency, rate.getSellPrice());
                }
                if (rate.getRateDate() != null) {
                    rateDates.put(currency, rate.getRateDate());
                }
                marketRatesConfigured = true;
            }
        } catch (Exception ex) {
            log.warn("Could not load the user market exchange rates: {}", ex.getMessage());
        }

        // Metal holdings valued at the latest user price per gram: one
        // (value, price currency) part per held metal, null when a held metal
        // has no usable user price.
        List<MetalValuationPart> metalParts = metalPartsAtUserPrices();

        // Portfolio total expressed in every currency: the target balance
        // stays as-is, every other holding is sold for UAH at its buy price
        // and the target currency is bought at its sell price (cross rate
        // buy(held) / sell(target)), and the metals valued at the user prices
        // follow the same rule with their price currency. Only computable
        // totals enter the map - a missing quote leaves that currency out
        // instead of showing a partial total that never looks authoritative.
        Map<Currency, BigDecimal> totalByCurrency = new EnumMap<>(Currency.class);
        if (metalParts != null) {
            for (Currency target : Currency.values()) {
                BigDecimal total = portfolioTotalInCurrency(
                        target, balancesByCurrency, buyPrices, sellPrices, metalParts);
                if (total != null) {
                    totalByCurrency.put(target, total);
                }
            }
        }

        // Metal value in UAH for the note line (null when the metals are not
        // valable): every metal part converted to UAH at the buy price of its
        // price currency.
        BigDecimal metalValueInUah = metalValueInUah(metalParts, buyPrices, sellPrices);

        return new MarketPortfolioSummaryDto(
                balancesByCurrency,
                totalByCurrency,
                buyPrices,
                sellPrices,
                rateDates,
                marketRatesConfigured,
                metalValueInUah,
                totalByCurrency.get(Currency.UAH),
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
        // as well (it is not guaranteed until the maturity close settles the
        // payout into cash; accruedInterest stays zero and never feeds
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

    /**
     * One metal holding valued at the user price: the value (weight x price
     * per gram) still denominated in the price currency, plus the currency
     * itself.
     */
    private record MetalValuationPart(BigDecimal valueInPriceCurrency, Currency priceCurrency) {
    }

    /**
     * Value of every held metal at the latest saved {@link UserMetalPrice}:
     * one part per held metal - weight x price per gram in the price
     * currency. {@code null} when a held metal has no usable user price;
     * empty when no precious metal account exists (a portfolio without
     * metals never depends on the user prices, so the price service is not
     * even consulted). Accounts with zero weight contribute nothing because
     * their value is zero.
     */
    private List<MetalValuationPart> metalPartsAtUserPrices() {
        try {
            // Weight held per metal; a portfolio without any precious metal
            // account has a zero metal value and never depends on the user
            // prices, so the price service is not even consulted.
            List<MetalHoldingsDto> holdings = getMetalHoldings();
            if (holdings.isEmpty()) {
                return List.of();
            }

            // Latest user-entered price of every metal (newest date of entry).
            Map<MetalType, UserMetalPrice> userPriceByMetal = new EnumMap<>(MetalType.class);
            for (UserMetalPrice price : userMetalPriceService.getLatestPrices()) {
                if (price != null && price.getMetalType() != null) {
                    userPriceByMetal.putIfAbsent(price.getMetalType(), price);
                }
            }

            List<MetalValuationPart> parts = new ArrayList<>();
            for (MetalHoldingsDto holding : holdings) {
                if (holding.totalWeightGrams() == null
                        || holding.totalWeightGrams().signum() == 0) {
                    continue;
                }
                UserMetalPrice userPrice = userPriceByMetal.get(holding.metalType());
                if (userPrice == null
                        || userPrice.getPricePerGram() == null
                        || userPrice.getPricePerGram().signum() <= 0
                        || userPrice.getCurrency() == null) {
                    log.warn("User metal price is missing for held {} - market-price totals not available",
                            holding.metalType());
                    return null;
                }
                parts.add(new MetalValuationPart(
                        holding.totalWeightGrams().multiply(userPrice.getPricePerGram()),
                        userPrice.getCurrency()));
            }
            return parts;
        } catch (Exception ex) {
            log.warn("Could not value metal holdings at the user prices: {}", ex.getMessage());
            return null;
        }
    }

    /**
     * The price the market pays for a currency (the buy side of the user
     * quote) when a holding is sold for UAH: the buy side when the user
     * entered one, otherwise the single sell side used as-is; UAH is the
     * base currency and needs no quote. {@code null} when the currency has
     * no usable quote at all.
     */
    private static BigDecimal effectiveBuyPrice(Currency currency,
            Map<Currency, BigDecimal> buyPrices, Map<Currency, BigDecimal> sellPrices) {
        if (currency == Currency.UAH) {
            return BigDecimal.ONE;
        }
        BigDecimal buy = buyPrices.get(currency);
        if (buy != null && buy.signum() > 0) {
            return buy;
        }
        BigDecimal sell = sellPrices.get(currency);
        if (sell != null && sell.signum() > 0) {
            return sell;
        }
        return null;
    }

    /**
     * The price the market charges for a currency (the sell side of the user
     * quote) when it is bought for UAH: the sell side when the user entered
     * one, otherwise the single buy side used as-is; UAH is the base
     * currency and needs no quote. {@code null} when the currency has no
     * usable quote at all.
     */
    private static BigDecimal effectiveSellPrice(Currency currency,
            Map<Currency, BigDecimal> buyPrices, Map<Currency, BigDecimal> sellPrices) {
        if (currency == Currency.UAH) {
            return BigDecimal.ONE;
        }
        BigDecimal sell = sellPrices.get(currency);
        if (sell != null && sell.signum() > 0) {
            return sell;
        }
        BigDecimal buy = buyPrices.get(currency);
        if (buy != null && buy.signum() > 0) {
            return buy;
        }
        return null;
    }

    /**
     * The whole portfolio expressed in {@code target}: the target balance
     * stays as-is, every other holding is sold for UAH at its buy price and
     * the target currency is bought at its sell price (cross rate
     * {@code buy(held) / sell(target)}), and every metal valued at the user
     * prices follows the same rule with its price currency (a metal priced
     * in the target currency needs no conversion). {@code null} when a
     * needed quote or a metal price is missing - a partial total must never
     * look authoritative.
     */
    private BigDecimal portfolioTotalInCurrency(Currency target,
            Map<Currency, BigDecimal> balancesByCurrency,
            Map<Currency, BigDecimal> buyPrices,
            Map<Currency, BigDecimal> sellPrices,
            List<MetalValuationPart> metalParts) {
        BigDecimal total = balancesByCurrency.getOrDefault(target, BigDecimal.ZERO);
        BigDecimal sellTarget = effectiveSellPrice(target, buyPrices, sellPrices);
        for (Map.Entry<Currency, BigDecimal> held : balancesByCurrency.entrySet()) {
            Currency heldCurrency = held.getKey();
            BigDecimal balance = held.getValue();
            if (heldCurrency == target || balance == null || balance.signum() == 0) {
                continue;
            }
            BigDecimal buyHeld = effectiveBuyPrice(heldCurrency, buyPrices, sellPrices);
            if (buyHeld == null || sellTarget == null) {
                log.warn("Market quote is missing to convert held {} into {} - market-price total in {} not available",
                        heldCurrency, target, target);
                return null;
            }
            total = total.add(balance.multiply(buyHeld)
                    .divide(sellTarget, CONVERSION_SCALE, RoundingMode.HALF_EVEN));
        }
        if (metalParts == null) {
            return null;
        }
        for (MetalValuationPart part : metalParts) {
            if (part.priceCurrency() == target) {
                total = total.add(part.valueInPriceCurrency());
                continue;
            }
            BigDecimal buyPriceCurrency = effectiveBuyPrice(part.priceCurrency(), buyPrices, sellPrices);
            if (buyPriceCurrency == null || sellTarget == null) {
                log.warn("Market quote is missing to convert the metal price currency {} into {} - market-price total in {} not available",
                        part.priceCurrency(), target, target);
                return null;
            }
            total = total.add(part.valueInPriceCurrency().multiply(buyPriceCurrency)
                    .divide(sellTarget, CONVERSION_SCALE, RoundingMode.HALF_EVEN));
        }
        return total.setScale(UAH_SCALE, RoundingMode.HALF_UP);
    }

    /**
     * Value of all metal holdings at the user prices in UAH for the note
     * line: every metal part converted to UAH at the buy price of its price
     * currency, or {@code null} when a price currency has no usable quote.
     */
    private static BigDecimal metalValueInUah(List<MetalValuationPart> metalParts,
            Map<Currency, BigDecimal> buyPrices, Map<Currency, BigDecimal> sellPrices) {
        if (metalParts == null) {
            return null;
        }
        BigDecimal metalValue = BigDecimal.ZERO;
        for (MetalValuationPart part : metalParts) {
            BigDecimal buy = effectiveBuyPrice(part.priceCurrency(), buyPrices, sellPrices);
            if (buy == null) {
                log.warn("Market quote is missing to convert the metal price currency {} into UAH - UAH metal value not available",
                        part.priceCurrency());
                return null;
            }
            metalValue = metalValue.add(part.valueInPriceCurrency().multiply(buy));
        }
        return metalValue.setScale(UAH_SCALE, RoundingMode.HALF_UP);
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

    @Override
    public List<MetalPerformanceDto> getMetalPerformance() {
        // Weight + current NBU valuation of every held metal (gold first).
        List<MetalHoldingsDto> holdings = getMetalHoldings();
        if (holdings.isEmpty()) {
            return List.of();
        }

        // Current NBU exchange rates: purchase values recorded in a foreign
        // account currency are converted at today's rate, the same convention
        // the rest of the home screen uses for foreign-currency balances.
        Map<Currency, BigDecimal> ratesToUah = new EnumMap<>(Currency.class);
        ratesToUah.put(Currency.UAH, BigDecimal.ONE);
        try {
            Map<String, BigDecimal> effectiveRates =
                    exchangeRateProviderService.getEffectiveRatesForDate(LocalDate.now());
            for (Currency currency : Currency.values()) {
                if (currency != Currency.UAH) {
                    BigDecimal rate = effectiveRates.get(currency.name());
                    if (rate != null) {
                        ratesToUah.put(currency, rate);
                    }
                }
            }
        } catch (Exception ex) {
            log.warn("Could not load NBU exchange rates for the metal cost basis: {}", ex.getMessage());
        }

        // Purchases aggregated per metal and account currency (ADD movements
        // only, so recorded withdrawal prices never enter the average). A
        // failure leaves the maps empty so the cost figures stay unknown
        // instead of showing a misleading gain/loss.
        Map<MetalType, BigDecimal> purchasedWeightByMetal = new EnumMap<>(MetalType.class);
        Map<MetalType, Map<Currency, BigDecimal>> purchasedValueByMetal = new EnumMap<>(MetalType.class);
        try {
            for (MetalPurchaseAggregateDto aggregate :
                    preciousMetalAccountService.aggregatePurchasesByMetalAndCurrency()) {
                if (aggregate == null || aggregate.metalType() == null || aggregate.currency() == null) {
                    continue;
                }
                purchasedWeightByMetal.merge(aggregate.metalType(),
                        aggregate.totalWeightGrams() != null ? aggregate.totalWeightGrams() : BigDecimal.ZERO,
                        BigDecimal::add);
                purchasedValueByMetal
                        .computeIfAbsent(aggregate.metalType(), metal -> new EnumMap<>(Currency.class))
                        .merge(aggregate.currency(),
                                aggregate.totalValue() != null ? aggregate.totalValue() : BigDecimal.ZERO,
                                BigDecimal::add);
            }
        } catch (Exception ex) {
            log.warn("Could not aggregate metal purchases for the cost basis: {}", ex.getMessage());
            purchasedWeightByMetal.clear();
            purchasedValueByMetal.clear();
        }

        List<MetalPerformanceDto> performance = new ArrayList<>();
        for (MetalHoldingsDto holding : holdings) {
            BigDecimal weight = holding.totalWeightGrams();

            // Fully withdrawn metal has no unrealized gain/loss.
            if (weight == null || weight.signum() <= 0) {
                continue;
            }

            // Average purchase price per gram in UAH (average cost method):
            // total purchase value of all ADD movements, converted per account
            // currency at the current NBU rate, divided by the total purchased
            // weight. Unknown when no purchase is recorded or a needed
            // exchange rate is missing.
            BigDecimal avgPurchasePricePerGramUah = null;
            Map<Currency, BigDecimal> valuesByCurrency =
                    purchasedValueByMetal.get(holding.metalType());
            BigDecimal purchasedWeight = purchasedWeightByMetal.get(holding.metalType());
            if (valuesByCurrency != null && purchasedWeight != null && purchasedWeight.signum() > 0) {
                BigDecimal totalPurchaseValueUah = BigDecimal.ZERO;
                boolean convertible = true;
                for (Map.Entry<Currency, BigDecimal> purchaseValue : valuesByCurrency.entrySet()) {
                    BigDecimal rate = ratesToUah.get(purchaseValue.getKey());
                    if (rate == null) {
                        convertible = false;
                        break;
                    }
                    totalPurchaseValueUah = totalPurchaseValueUah.add(purchaseValue.getValue().multiply(rate));
                }
                if (convertible) {
                    avgPurchasePricePerGramUah = totalPurchaseValueUah
                            .divide(purchasedWeight, PRICE_SCALE, RoundingMode.HALF_UP);
                } else {
                    log.warn("NBU exchange rate is missing for a {} purchase currency - cost basis not available",
                            holding.metalType());
                }
            }

            // Cost basis of the currently held grams and the unrealized
            // gain/loss of the NBU valuation over it, in UAH and percent.
            BigDecimal costBasisUah = avgPurchasePricePerGramUah != null
                    ? avgPurchasePricePerGramUah.multiply(weight).setScale(UAH_SCALE, RoundingMode.HALF_UP)
                    : null;
            BigDecimal currentValueUah = holding.valueInUah();
            BigDecimal gainLossUah = currentValueUah != null && costBasisUah != null
                    ? currentValueUah.subtract(costBasisUah)
                    : null;
            BigDecimal gainLossPercent = gainLossUah != null && costBasisUah.signum() > 0
                    ? gainLossUah.multiply(BigDecimal.valueOf(100))
                        .divide(costBasisUah, PERCENT_SCALE, RoundingMode.HALF_UP)
                    : null;

            performance.add(new MetalPerformanceDto(
                    holding.metalType(),
                    holding.valCode(),
                    weight,
                    avgPurchasePricePerGramUah,
                    costBasisUah,
                    currentValueUah,
                    gainLossUah,
                    gainLossPercent
            ));
        }
        return performance;
    }

    @Override
    public List<MetalPerformanceUserDto> getMetalPerformanceWithUserPrices() {
        // Weight of every held metal (gold first) - the same basis the
        // NBU-driven performance block uses.
        List<MetalHoldingsDto> holdings = getMetalHoldings();
        if (holdings.isEmpty()) {
            return List.of();
        }

        // Latest user-entered price of every metal (newest date of entry).
        // A failure leaves the map empty so the block degrades to the
        // "please enter your prices" state instead of an error page.
        Map<MetalType, UserMetalPrice> userPriceByMetal = new EnumMap<>(MetalType.class);
        try {
            for (UserMetalPrice price : userMetalPriceService.getLatestPrices()) {
                if (price != null && price.getMetalType() != null) {
                    userPriceByMetal.putIfAbsent(price.getMetalType(), price);
                }
            }
        } catch (Exception ex) {
            log.warn("Could not load user metal prices: {}", ex.getMessage());
        }

        // Current NBU exchange rates, used ONLY to convert purchase costs
        // recorded in a currency other than the user's price currency; the
        // valuation itself always happens in the price currency.
        Map<Currency, BigDecimal> ratesToUah = new EnumMap<>(Currency.class);
        ratesToUah.put(Currency.UAH, BigDecimal.ONE);
        try {
            Map<String, BigDecimal> effectiveRates =
                    exchangeRateProviderService.getEffectiveRatesForDate(LocalDate.now());
            for (Currency currency : Currency.values()) {
                if (currency != Currency.UAH) {
                    BigDecimal rate = effectiveRates.get(currency.name());
                    if (rate != null) {
                        ratesToUah.put(currency, rate);
                    }
                }
            }
        } catch (Exception ex) {
            log.warn("Could not load NBU exchange rates for the user-price cost basis: {}", ex.getMessage());
        }

        // Purchases aggregated per metal and account currency (ADD movements
        // only) - the same source the NBU-driven block averages over.
        Map<MetalType, BigDecimal> purchasedWeightByMetal = new EnumMap<>(MetalType.class);
        Map<MetalType, Map<Currency, BigDecimal>> purchasedValueByMetal = new EnumMap<>(MetalType.class);
        try {
            for (MetalPurchaseAggregateDto aggregate :
                    preciousMetalAccountService.aggregatePurchasesByMetalAndCurrency()) {
                if (aggregate == null || aggregate.metalType() == null || aggregate.currency() == null) {
                    continue;
                }
                purchasedWeightByMetal.merge(aggregate.metalType(),
                        aggregate.totalWeightGrams() != null ? aggregate.totalWeightGrams() : BigDecimal.ZERO,
                        BigDecimal::add);
                purchasedValueByMetal
                        .computeIfAbsent(aggregate.metalType(), metal -> new EnumMap<>(Currency.class))
                        .merge(aggregate.currency(),
                                aggregate.totalValue() != null ? aggregate.totalValue() : BigDecimal.ZERO,
                                BigDecimal::add);
            }
        } catch (Exception ex) {
            log.warn("Could not aggregate metal purchases for the user-price cost basis: {}", ex.getMessage());
            purchasedWeightByMetal.clear();
            purchasedValueByMetal.clear();
        }

        List<MetalPerformanceUserDto> performance = new ArrayList<>();
        for (MetalHoldingsDto holding : holdings) {
            BigDecimal weight = holding.totalWeightGrams();

            // Fully withdrawn metal has no unrealized gain/loss.
            if (weight == null || weight.signum() <= 0) {
                continue;
            }

            UserMetalPrice userPrice = userPriceByMetal.get(holding.metalType());
            if (userPrice == null
                    || userPrice.getPricePerGram() == null
                    || userPrice.getPricePerGram().signum() <= 0
                    || userPrice.getCurrency() == null) {
                // No price entered for this metal yet: the view asks the
                // user to set one in Settings -> Set Metal Prices.
                performance.add(MetalPerformanceUserDto.withoutPrice(
                        holding.metalType(), holding.valCode(), weight));
                continue;
            }

            Currency priceCurrency = userPrice.getCurrency();
            BigDecimal pricePerGram = userPrice.getPricePerGram();

            // Average purchase price per gram in the price currency (average
            // cost method): purchases recorded in the same currency count
            // as-is - no conversion - while foreign-currency purchases are
            // converted at the current NBU rate before averaging.
            BigDecimal avgPurchasePricePerGram = null;
            boolean costConverted = false;
            Map<Currency, BigDecimal> valuesByCurrency =
                    purchasedValueByMetal.get(holding.metalType());
            BigDecimal purchasedWeight = purchasedWeightByMetal.get(holding.metalType());
            if (valuesByCurrency != null && purchasedWeight != null && purchasedWeight.signum() > 0) {
                BigDecimal totalPurchaseValue = BigDecimal.ZERO;
                boolean convertible = true;
                for (Map.Entry<Currency, BigDecimal> purchaseValue : valuesByCurrency.entrySet()) {
                    BigDecimal convertedValue = convertToCurrency(
                            purchaseValue.getValue(), purchaseValue.getKey(), priceCurrency, ratesToUah);
                    if (convertedValue == null) {
                        convertible = false;
                        break;
                    }
                    if (purchaseValue.getKey() != priceCurrency) {
                        costConverted = true;
                    }
                    totalPurchaseValue = totalPurchaseValue.add(convertedValue);
                }
                if (convertible) {
                    avgPurchasePricePerGram = totalPurchaseValue
                            .divide(purchasedWeight, PRICE_SCALE, RoundingMode.HALF_UP);
                } else {
                    log.warn("NBU exchange rate is missing for a {} purchase currency - cost basis in {} not available",
                            holding.metalType(), priceCurrency);
                }
            }

            // Cost basis of the currently held grams and the unrealized
            // gain/loss of the user-price valuation over it, in the price
            // currency and in percent.
            BigDecimal costBasis = avgPurchasePricePerGram != null
                    ? avgPurchasePricePerGram.multiply(weight).setScale(UAH_SCALE, RoundingMode.HALF_UP)
                    : null;
            BigDecimal currentValue = weight.multiply(pricePerGram)
                    .setScale(UAH_SCALE, RoundingMode.HALF_UP);
            BigDecimal gainLoss = costBasis != null
                    ? currentValue.subtract(costBasis)
                    : null;
            BigDecimal gainLossPercent = gainLoss != null && costBasis.signum() > 0
                    ? gainLoss.multiply(BigDecimal.valueOf(100))
                        .divide(costBasis, PERCENT_SCALE, RoundingMode.HALF_UP)
                    : null;

            performance.add(new MetalPerformanceUserDto(
                    holding.metalType(),
                    holding.valCode(),
                    weight,
                    priceCurrency,
                    pricePerGram,
                    userPrice.getEntryDate(),
                    userPrice.getSavedAt(),
                    avgPurchasePricePerGram,
                    costBasis,
                    currentValue,
                    gainLoss,
                    gainLossPercent,
                    costConverted
            ));
        }
        return performance;
    }

    /**
     * Converts a purchase value into the currency of the user's price. Same
     * currency: returned unchanged (no conversion). Different currency:
     * converted through the current NBU rates (rate of the purchase currency
     * over the rate of the price currency, both expressed in UAH), or
     * {@code null} when a needed rate is unavailable.
     */
    private static BigDecimal convertToCurrency(BigDecimal value,
                                                Currency from,
                                                Currency to,
                                                Map<Currency, BigDecimal> ratesToUah) {
        if (value == null || from == null || to == null) {
            return null;
        }
        if (from == to) {
            return value; // same currency as the user price: no conversion needed
        }
        BigDecimal rateFrom = ratesToUah.get(from);
        BigDecimal rateTo = ratesToUah.get(to);
        if (rateFrom == null || rateTo == null || rateTo.signum() == 0) {
            return null;
        }
        return value.multiply(rateFrom).divide(rateTo, CONVERSION_SCALE, RoundingMode.HALF_EVEN);
    }
}
