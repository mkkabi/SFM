package com.dnu.sfm.service;

import com.dnu.sfm.model.ExchangeRate;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

public interface ExchangeRateProviderService {

    /**
     * Returns a map containing the rates for USD and EUR quoted against UAH.
     * e.g., "USD" -> 41.5000, "EUR" -> 44.8000
     *
     * <p>Persistence-first: rates already stored in the database for the
     * requested date (or the closest earlier published date, so weekends and
     * holidays resolve to the last business day) are served without any
     * remote call. Only when the database has nothing usable are the rates
     * pulled from the NBU API - and the fetched rows are persisted for all
     * later reads. If the API is unreachable too, the newest persisted rates
     * at or before the requested date are returned as a last resort.</p>
     */
    Map<String, BigDecimal> getEffectiveRatesForDate(LocalDate date);

    /**
     * Full NBU rate sheet (every published currency) for the given date,
     * following the same persistence-first flow as
     * {@link #getEffectiveRatesForDate(LocalDate)}: stored rows first, then a
     * refresh from the NBU API that is persisted on arrival, then the newest
     * stored sheet as a last resort. Returns an empty list when no rate data
     * could be resolved at all.
     */
    List<ExchangeRate> getFullRateSheetForDate(LocalDate date);
}
