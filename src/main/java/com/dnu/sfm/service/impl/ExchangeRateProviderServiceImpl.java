package com.dnu.sfm.service.impl;

import com.dnu.sfm.client.NbuExchangeRateClient;
import com.dnu.sfm.model.ExchangeRate;
import com.dnu.sfm.model.NbuExchangeRate;
import com.dnu.sfm.repository.NbuExchangeRateRepository;
import com.dnu.sfm.service.ExchangeRateProviderService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

@Slf4j
@Service
@RequiredArgsConstructor
public class ExchangeRateProviderServiceImpl implements ExchangeRateProviderService {

    /** Days walked back (in the database and against the API) for weekends or official holidays. */
    private static final int MAX_FALLBACK_DAYS = 5;

    private final NbuExchangeRateClient nbuClient;
    private final NbuExchangeRateRepository exchangeRateRepository;
    private final Map<LocalDate, Map<String, BigDecimal>> rateCache = new ConcurrentHashMap<>();

    @Override
    public Map<String, BigDecimal> getEffectiveRatesForDate(LocalDate date) {
        if (date == null) {
            date = LocalDate.now();
        }

        if (rateCache.containsKey(date)) {
            return rateCache.get(date);
        }

        // 1. Persisted rates: the database is the primary source, no remote call.
        Map<String, BigDecimal> rates = Collections.emptyMap();
        try {
            rates = extractUsdAndEur(findPersistedRowsForDate(date));
        } catch (Exception ex) {
            log.warn("Persisted exchange rate lookup failed, falling back to the NBU API: {}", ex.getMessage());
        }

        // 2. Nothing usable stored: refresh from the NBU API and persist the payload.
        if (rates.isEmpty()) {
            rates = extractUsdAndEur(fetchFromNbuAndPersist(date));
        }

        // 3. API also unavailable (offline / outage): last resort - the newest
        //    rates stored at or before the requested date.
        if (rates.isEmpty()) {
            rates = findNewestPersistedRatesAtOrBefore(date);
        }

        if (rates.isEmpty()) {
            throw new IllegalStateException("Unable to retrieve valid exchange rates from NBU for date: " + date);
        }

        rateCache.put(date, rates);
        return rates;
    }

    @Override
    public List<ExchangeRate> getFullRateSheetForDate(LocalDate date) {
        if (date == null) {
            date = LocalDate.now();
        }

        List<NbuExchangeRate> rows = Collections.emptyList();
        try {
            rows = findPersistedRowsForDate(date);
        } catch (Exception ex) {
            log.warn("Persisted exchange rate lookup failed, falling back to the NBU API: {}", ex.getMessage());
        }

        if (rows.isEmpty()) {
            rows = fetchFromNbuAndPersist(date);
        }

        if (rows.isEmpty()) {
            rows = findNewestPersistedRowsAtOrBefore(date);
        }

        return rows.stream().map(NbuExchangeRate::toDto).toList();
    }

    // ------------------------------------------------------------------
    // Database lookups
    // ------------------------------------------------------------------

    /**
     * Rows of the closest stored date that carries a usable USD/EUR pair,
     * walking back day by day over weekends and official holidays.
     */
    private List<NbuExchangeRate> findPersistedRowsForDate(LocalDate date) {
        for (int offset = 0; offset < MAX_FALLBACK_DAYS; offset++) {
            LocalDate candidate = date.minusDays(offset);
            List<NbuExchangeRate> stored = exchangeRateRepository.findByRateDate(candidate);
            if (hasUsdAndEur(stored)) {
                if (offset > 0) {
                    log.info("Using persisted NBU rates dated {} for requested date {}", candidate, date);
                }
                return stored;
            }
        }
        return Collections.emptyList();
    }

    /**
     * Last-resort offline fallback: newest stored USD/EUR rates at or before
     * the requested date, no matter how old, so recording keeps working when
     * neither the database window nor the API can serve the exact date.
     */
    private Map<String, BigDecimal> findNewestPersistedRatesAtOrBefore(LocalDate date) {
        Optional<NbuExchangeRate> usd = exchangeRateRepository
                .findTopByValCodeAndRateDateLessThanEqualOrderByRateDateDesc("USD", date);
        Optional<NbuExchangeRate> eur = exchangeRateRepository
                .findTopByValCodeAndRateDateLessThanEqualOrderByRateDateDesc("EUR", date);

        if (usd.isPresent() && eur.isPresent()) {
            log.warn("NBU API unavailable and no rates stored for {} - using the newest persisted "
                            + "USD/EUR rates dated {}", date, usd.get().getRateDate());
            Map<String, BigDecimal> rates = new HashMap<>();
            rates.put("USD", usd.get().getRate());
            rates.put("EUR", eur.get().getRate());
            return rates;
        }
        return Collections.emptyMap();
    }

    /** Newest stored sheet at or before the requested date (offline fallback for the rate widget). */
    private List<NbuExchangeRate> findNewestPersistedRowsAtOrBefore(LocalDate date) {
        Optional<LocalDate> newestDate = exchangeRateRepository
                .findTopByRateDateLessThanEqualOrderByRateDateDesc(date)
                .map(NbuExchangeRate::getRateDate);
        if (newestDate.isEmpty()) {
            return Collections.emptyList();
        }

        log.warn("NBU API unavailable and no sheet stored for {} - using the newest persisted "
                + "rate sheet dated {}", date, newestDate.get());
        List<NbuExchangeRate> rows = exchangeRateRepository.findByRateDate(newestDate.get());
        return hasUsdAndEur(rows) ? rows : Collections.emptyList();
    }

    // ------------------------------------------------------------------
    // NBU API refresh + persistence
    // ------------------------------------------------------------------

    /**
     * Pulls rates from the NBU API, walking back up to {@link #MAX_FALLBACK_DAYS}
     * days over weekends/holidays, and persists every fetched payload. Returns
     * the rows of the first date that carries a usable USD/EUR pair.
     */
    private List<NbuExchangeRate> fetchFromNbuAndPersist(LocalDate date) {
        LocalDate lookupDate = date;

        for (int attempts = 0; attempts < MAX_FALLBACK_DAYS; attempts++) {
            List<ExchangeRate> apiRates = null;
            try {
                apiRates = nbuClient.getRatesForDate(lookupDate);
            } catch (Exception ex) {
                log.warn("Could not fetch NBU rates for {}: {}", lookupDate, ex.getMessage());
            }

            if (apiRates != null && !apiRates.isEmpty()) {
                List<NbuExchangeRate> entities = persistRates(apiRates, lookupDate);
                if (hasUsdAndEur(entities)) {
                    return entities;
                }
            }

            lookupDate = lookupDate.minusDays(1);
        }

        return Collections.emptyList();
    }

    /**
     * Transactional bulk upsert of one fetched API payload keyed by the
     * natural business key (rate date, currency code): stored rows are updated
     * in place, unseen rows are inserted. Persistence failures are logged but
     * never prevent the freshly fetched rates from being used.
     */
    private List<NbuExchangeRate> persistRates(List<ExchangeRate> apiRates, LocalDate fallbackDate) {
        List<NbuExchangeRate> entities = new ArrayList<>();
        for (ExchangeRate dto : apiRates) {
            try {
                entities.add(NbuExchangeRate.fromDto(dto, fallbackDate));
            } catch (IllegalStateException ex) {
                log.warn("Skipping invalid NBU exchange rate record: {}", ex.getMessage());
            }
        }
        if (entities.isEmpty()) {
            return entities;
        }

        try {
            LocalDate minDate = null;
            LocalDate maxDate = null;
            for (NbuExchangeRate entity : entities) {
                if (minDate == null || entity.getRateDate().isBefore(minDate)) {
                    minDate = entity.getRateDate();
                }
                if (maxDate == null || entity.getRateDate().isAfter(maxDate)) {
                    maxDate = entity.getRateDate();
                }
            }

            // One bulk load covering the incoming window instead of a SELECT
            // per row; the map is keyed by the natural business key.
            Map<String, NbuExchangeRate> existingByKey = new HashMap<>();
            for (NbuExchangeRate stored : exchangeRateRepository.findByRateDateBetween(minDate, maxDate)) {
                existingByKey.put(businessKey(stored), stored);
            }

            List<NbuExchangeRate> toSave = new ArrayList<>();
            for (NbuExchangeRate incoming : entities) {
                NbuExchangeRate existing = existingByKey.get(businessKey(incoming));
                if (existing != null) {
                    // Same (date, currency) row: update in place, keep the identity.
                    existing.setRate(incoming.getRate());
                    existing.setNumericCode(incoming.getNumericCode());
                    existing.setNameUa(incoming.getNameUa());
                    toSave.add(existing);
                } else {
                    toSave.add(incoming);
                }
            }

            exchangeRateRepository.saveAll(toSave);
            log.info("Persisted {} NBU exchange rate row(s) dated {} (from the NBU API)",
                    toSave.size(), maxDate);
        } catch (Exception ex) {
            log.warn("Could not persist NBU exchange rates: {}", ex.getMessage());
        }

        return entities;
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    /** Natural business key of a stored rate row: rate date + currency code. */
    private static String businessKey(NbuExchangeRate entity) {
        if (entity.getRateDate() == null || entity.getValCode() == null) {
            return null;
        }
        return entity.getRateDate() + "|" + entity.getValCode().trim().toUpperCase();
    }

    /** Whether the rows carry the USD/EUR pair required for conversions. */
    private static boolean hasUsdAndEur(List<NbuExchangeRate> rows) {
        boolean usd = false;
        boolean eur = false;
        for (NbuExchangeRate row : rows) {
            if ("USD".equalsIgnoreCase(row.getValCode())) {
                usd = true;
            } else if ("EUR".equalsIgnoreCase(row.getValCode())) {
                eur = true;
            }
        }
        return usd && eur;
    }

    private static Map<String, BigDecimal> extractUsdAndEur(List<NbuExchangeRate> rows) {
        Map<String, BigDecimal> extracted = new HashMap<>();
        for (NbuExchangeRate row : rows) {
            if ("USD".equalsIgnoreCase(row.getValCode())) {
                extracted.put("USD", row.getRate());
            } else if ("EUR".equalsIgnoreCase(row.getValCode())) {
                extracted.put("EUR", row.getRate());
            }
        }
        return (extracted.containsKey("USD") && extracted.containsKey("EUR")) ? extracted : Collections.emptyMap();
    }
}
