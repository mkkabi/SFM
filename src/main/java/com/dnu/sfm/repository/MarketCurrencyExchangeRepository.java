package com.dnu.sfm.repository;

import com.dnu.sfm.model.Currency;
import com.dnu.sfm.model.MarketCurrencyExchange;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.Optional;

@Repository
public interface MarketCurrencyExchangeRepository extends JpaRepository<MarketCurrencyExchange, Long> {

    /** One stored row per (currency, rate date) - the upsert key of the feature. */
    Optional<MarketCurrencyExchange> findByCurrencyAndRateDate(Currency currency, LocalDate rateDate);

    /**
     * The latest stored rate of one currency: newest rate date first, the most
     * recently saved row wins when several share a rate date.
     */
    Optional<MarketCurrencyExchange> findTopByCurrencyOrderByRateDateDescSavedAtDesc(Currency currency);

    /** The row saved last over all currencies - the "rates last saved" indicator. */
    Optional<MarketCurrencyExchange> findTopByOrderBySavedAtDesc();
}
