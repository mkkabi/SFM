package com.dnu.sfm.service;

import com.dnu.sfm.model.Currency;
import com.dnu.sfm.model.MarketCurrencyExchange;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/**
 * Business logic for the user-entered market exchange rates feature
 * ("Settings &rarr; Exchange Rates"): persists the buy/sell prices the user
 * types in for the available currencies of {@link Currency} (the base
 * currency UAH excluded) together with their rate date, and serves the latest
 * saved quote of every currency for pre-filling the form.
 */
public interface MarketCurrencyExchangeService {

    /**
     * Persists one rate row per currency as a single atomic transaction. Rows
     * that already exist for the same (currency, rate date) are updated in
     * place - each of the two prices only when the user provided it, so a
     * submission can refresh just one side of the quote - the rest are
     * inserted. Entries without any price are skipped, so the user can update
     * only some of the currencies at once.
     *
     * @param rates the market rates to store (currency, buy price, sell
     *              price, rate date)
     * @return the number of rate rows actually persisted
     */
    int saveRates(List<MarketCurrencyExchange> rates);

    /**
     * The latest saved rate of every currency that has one: the row with the
     * newest rate date, the most recently saved one winning a tie.
     */
    List<MarketCurrencyExchange> getLatestRates();

    /**
     * The latest saved rate of one currency, or empty when the user never
     * entered a rate for it.
     */
    Optional<MarketCurrencyExchange> findLatestForCurrency(Currency currency);

    /**
     * When the rates were last saved over all currencies - the date shown
     * next to the "rates last saved" indicator of the form.
     */
    Optional<LocalDateTime> findLastSavedAt();
}
