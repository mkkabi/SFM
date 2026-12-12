package com.dnu.sfm.service.impl;

import com.dnu.sfm.model.Currency;
import com.dnu.sfm.model.MarketCurrencyExchange;
import com.dnu.sfm.repository.MarketCurrencyExchangeRepository;
import com.dnu.sfm.service.MarketCurrencyExchangeService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Default implementation: upsert keyed by (currency, rate date) - a rate
 * saved for a date that already stores one is updated in place instead of
 * piling up duplicate rows - and day-granular "latest rate" reads for
 * pre-filling the form.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class MarketCurrencyExchangeServiceImpl implements MarketCurrencyExchangeService {

    /** Stored precision of a market price (matches the DB column). */
    private static final int PRICE_SCALE = 6;

    private final MarketCurrencyExchangeRepository marketCurrencyExchangeRepository;

    @Override
    @Transactional
    public int saveRates(List<MarketCurrencyExchange> rates) {
        if (rates == null || rates.isEmpty()) {
            return 0;
        }

        int saved = 0;
        for (MarketCurrencyExchange rate : rates) {
            if (rate == null
                    || rate.getCurrency() == null
                    || rate.getRateDate() == null
                    || rate.getCurrency() == Currency.UAH) {
                continue;
            }
            boolean hasBuy = hasPrice(rate.getBuyPrice());
            boolean hasSell = hasPrice(rate.getSellPrice());
            if (!hasBuy && !hasSell) {
                // Nothing typed for this currency: leave any stored row as is.
                continue;
            }

            // Natural business key (currency, rate date): the same date is
            // updated in place - each provided price overwrites the stored
            // one, a blank field keeps the stored value; any other date
            // appends a new row.
            MarketCurrencyExchange existing = marketCurrencyExchangeRepository
                    .findByCurrencyAndRateDate(rate.getCurrency(), rate.getRateDate())
                    .orElse(null);

            if (existing != null) {
                if (hasBuy) {
                    existing.setBuyPrice(rate.getBuyPrice().setScale(PRICE_SCALE, RoundingMode.HALF_UP));
                }
                if (hasSell) {
                    existing.setSellPrice(rate.getSellPrice().setScale(PRICE_SCALE, RoundingMode.HALF_UP));
                }
                existing.setSavedAt(LocalDateTime.now());
                marketCurrencyExchangeRepository.save(existing);
                log.info("Updated market rate of {} to buy {} / sell {} UAH dated {}",
                        existing.getCurrency(), existing.getBuyPrice(),
                        existing.getSellPrice(), existing.getRateDate());
            } else {
                marketCurrencyExchangeRepository.save(new MarketCurrencyExchange(
                        rate.getCurrency(),
                        hasBuy ? rate.getBuyPrice().setScale(PRICE_SCALE, RoundingMode.HALF_UP) : null,
                        hasSell ? rate.getSellPrice().setScale(PRICE_SCALE, RoundingMode.HALF_UP) : null,
                        rate.getRateDate()));
                log.info("Saved market rate of {} at buy {} / sell {} UAH dated {}",
                        rate.getCurrency(), rate.getBuyPrice(),
                        rate.getSellPrice(), rate.getRateDate());
            }
            saved++;
        }
        return saved;
    }

    @Override
    @Transactional(readOnly = true)
    public List<MarketCurrencyExchange> getLatestRates() {
        // One latest row per available currency (base UAH excluded), in the
        // fixed Currency display order so the form renders deterministically.
        List<MarketCurrencyExchange> latest = new ArrayList<>();
        for (Currency currency : Currency.values()) {
            if (currency == Currency.UAH) {
                continue;
            }
            findLatestForCurrency(currency).ifPresent(latest::add);
        }
        return latest;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<MarketCurrencyExchange> findLatestForCurrency(Currency currency) {
        if (currency == null || currency == Currency.UAH) {
            return Optional.empty();
        }
        return marketCurrencyExchangeRepository
                .findTopByCurrencyOrderByRateDateDescSavedAtDesc(currency);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<LocalDateTime> findLastSavedAt() {
        return marketCurrencyExchangeRepository.findTopByOrderBySavedAtDesc()
                .map(MarketCurrencyExchange::getSavedAt);
    }

    /** A stored price counts as provided when it is present and positive. */
    private static boolean hasPrice(java.math.BigDecimal price) {
        return price != null && price.signum() > 0;
    }
}
