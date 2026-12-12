package com.dnu.sfm.service.impl;

import com.dnu.sfm.model.Currency;
import com.dnu.sfm.model.MarketCurrencyExchange;
import com.dnu.sfm.repository.MarketCurrencyExchangeRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Verifies the persistence behavior of the "Settings &rarr; Exchange Rates"
 * feature: rates are upserted keyed by (currency, rate date) - a rate saved
 * for a date that already stores one updates that row in place (each price
 * only when provided), any other date appends a new row - the base currency
 * UAH is never stored, empty rows are skipped, and the latest-rate reads
 * serve the newest quote of every available currency.
 */
@ExtendWith(MockitoExtension.class)
class MarketCurrencyExchangeServiceImplTest {

    private static final LocalDate RATE_DATE = LocalDate.of(2026, 12, 11);
    private static final LocalDate OTHER_DATE = LocalDate.of(2026, 12, 10);

    @Mock
    private MarketCurrencyExchangeRepository repository;

    @InjectMocks
    private MarketCurrencyExchangeServiceImpl service;

    // ------------------------------------------------------------------
    // saveRates: upsert by (currency, rate date)
    // ------------------------------------------------------------------

    @Test
    @DisplayName("saveRates: a rate for a date that already stores one updates the stored row in place")
    void saveRatesSameDateUpdatesExistingRow() {
        MarketCurrencyExchange stored = new MarketCurrencyExchange(
                Currency.USD, bd("41.10"), bd("41.60"), RATE_DATE);
        stored.setId(7L);
        when(repository.findByCurrencyAndRateDate(Currency.USD, RATE_DATE))
                .thenReturn(Optional.of(stored));

        int saved = service.saveRates(List.of(new MarketCurrencyExchange(
                Currency.USD, bd("42.05"), bd("42.55"), RATE_DATE)));

        assertThat(saved).isEqualTo(1);
        ArgumentCaptor<MarketCurrencyExchange> captor =
                ArgumentCaptor.forClass(MarketCurrencyExchange.class);
        verify(repository).save(captor.capture());
        // in-place update: the very same stored entity (same id) is re-saved,
        // so no duplicate row for the same (currency, date) can be created
        assertThat(captor.getValue()).isSameAs(stored);
        assertThat(captor.getValue().getId()).isEqualTo(7L);
        assertThat(captor.getValue().getBuyPrice()).isEqualByComparingTo("42.050000");
        assertThat(captor.getValue().getSellPrice()).isEqualByComparingTo("42.550000");
    }

    @Test
    @DisplayName("saveRates: updating an existing row refreshes its saved-at stamp")
    void saveRatesSameDateRefreshesSavedAt() {
        MarketCurrencyExchange stored = new MarketCurrencyExchange(
                Currency.EUR, bd("44.10"), bd("44.90"), RATE_DATE);
        LocalDateTime before = stored.getSavedAt();
        when(repository.findByCurrencyAndRateDate(Currency.EUR, RATE_DATE))
                .thenReturn(Optional.of(stored));

        service.saveRates(List.of(new MarketCurrencyExchange(
                Currency.EUR, null, bd("45.20"), RATE_DATE)));

        ArgumentCaptor<MarketCurrencyExchange> captor =
                ArgumentCaptor.forClass(MarketCurrencyExchange.class);
        verify(repository).save(captor.capture());
        assertThat(captor.getValue().getBuyPrice()).isEqualByComparingTo("44.100000");
        assertThat(captor.getValue().getSellPrice()).isEqualByComparingTo("45.200000");
        assertThat(captor.getValue().getSavedAt()).isAfterOrEqualTo(before);
    }

    @Test
    @DisplayName("saveRates: a rate for a date with nothing stored appends a new row")
    void saveRatesNewDateInsertsNewRow() {
        when(repository.findByCurrencyAndRateDate(Currency.USD, RATE_DATE))
                .thenReturn(Optional.empty());

        int saved = service.saveRates(List.of(new MarketCurrencyExchange(
                Currency.USD, bd("42.00"), bd("42.50"), RATE_DATE)));

        assertThat(saved).isEqualTo(1);
        ArgumentCaptor<MarketCurrencyExchange> captor =
                ArgumentCaptor.forClass(MarketCurrencyExchange.class);
        verify(repository).save(captor.capture());
        MarketCurrencyExchange inserted = captor.getValue();
        assertThat(inserted.getCurrency()).isEqualTo(Currency.USD);
        assertThat(inserted.getBuyPrice()).isEqualByComparingTo("42.000000");
        assertThat(inserted.getSellPrice()).isEqualByComparingTo("42.500000");
        assertThat(inserted.getRateDate()).isEqualTo(RATE_DATE);
    }

    @Test
    @DisplayName("saveRates: two currencies on the same date are stored independently")
    void saveRatesSeveralCurrenciesSameDate() {
        when(repository.findByCurrencyAndRateDate(any(), any())).thenReturn(Optional.empty());

        int saved = service.saveRates(List.of(
                new MarketCurrencyExchange(Currency.USD, bd("41.90"), bd("42.30"), RATE_DATE),
                new MarketCurrencyExchange(Currency.EUR, bd("45.10"), bd("45.80"), RATE_DATE)));

        assertThat(saved).isEqualTo(2);
        ArgumentCaptor<MarketCurrencyExchange> captor =
                ArgumentCaptor.forClass(MarketCurrencyExchange.class);
        verify(repository, times(2)).save(captor.capture());
        List<MarketCurrencyExchange> insertedRows = captor.getAllValues();
        assertThat(insertedRows).extracting(MarketCurrencyExchange::getCurrency)
                .containsExactly(Currency.USD, Currency.EUR);
        assertThat(insertedRows).allMatch(row -> RATE_DATE.equals(row.getRateDate()));
    }

    @Test
    @DisplayName("saveRates: a blank field keeps the stored price, a fully empty row is skipped")
    void saveRatesBlankFieldsKeepStoredPricesAndEmptyRowsSkipped() {
        MarketCurrencyExchange storedUsd = new MarketCurrencyExchange(
                Currency.USD, bd("41.10"), bd("41.60"), RATE_DATE);
        when(repository.findByCurrencyAndRateDate(Currency.USD, RATE_DATE))
                .thenReturn(Optional.of(storedUsd));

        int saved = service.saveRates(List.of(
                // only the sell side is retyped - the buy side must survive
                new MarketCurrencyExchange(Currency.USD, null, bd("42.10"), RATE_DATE),
                // nothing typed at all - skipped, no lookup, no write
                new MarketCurrencyExchange(Currency.EUR, null, null, RATE_DATE)));

        assertThat(saved).isEqualTo(1);
        ArgumentCaptor<MarketCurrencyExchange> captor =
                ArgumentCaptor.forClass(MarketCurrencyExchange.class);
        verify(repository).save(captor.capture());
        assertThat(captor.getValue()).isSameAs(storedUsd);
        // the blank buy field kept the stored price, the retyped sell overwrote it
        assertThat(storedUsd.getBuyPrice()).isEqualByComparingTo("41.100000");
        assertThat(storedUsd.getSellPrice()).isEqualByComparingTo("42.100000");
    }

    @Test
    @DisplayName("saveRates: the base currency UAH is never stored")
    void saveRatesRejectsBaseCurrencyUah() {
        int saved = service.saveRates(List.of(new MarketCurrencyExchange(
                Currency.UAH, bd("1.00"), bd("1.00"), RATE_DATE)));

        assertThat(saved).isEqualTo(0);
        verify(repository, never()).save(any(MarketCurrencyExchange.class));
    }

    @Test
    @DisplayName("saveRates: nothing submitted (or a null list) persists nothing")
    void saveRatesHandlesEmptyInput() {
        assertThat(service.saveRates(List.of())).isZero();
        assertThat(service.saveRates(null)).isZero();
        verify(repository, never()).save(any(MarketCurrencyExchange.class));
    }

    // ------------------------------------------------------------------
    // Latest-rate reads
    // ------------------------------------------------------------------

    @Test
    @DisplayName("getLatestRates: the newest quote of every available currency, base UAH excluded")
    void getLatestRatesSkipsBaseCurrency() {
        when(repository.findTopByCurrencyOrderByRateDateDescSavedAtDesc(Currency.USD))
                .thenReturn(Optional.of(new MarketCurrencyExchange(
                        Currency.USD, bd("41.90"), bd("42.30"), RATE_DATE)));
        when(repository.findTopByCurrencyOrderByRateDateDescSavedAtDesc(Currency.EUR))
                .thenReturn(Optional.of(new MarketCurrencyExchange(
                        Currency.EUR, bd("45.10"), bd("45.80"), OTHER_DATE)));

        List<MarketCurrencyExchange> latest = service.getLatestRates();

        assertThat(latest).extracting(MarketCurrencyExchange::getCurrency)
                .containsExactly(Currency.USD, Currency.EUR);
    }

    @Test
    @DisplayName("findLatestForCurrency: the base currency UAH never has a market rate")
    void findLatestForCurrencyRejectsBaseCurrency() {
        assertThat(service.findLatestForCurrency(Currency.UAH)).isEmpty();
        verify(repository, never()).findTopByCurrencyOrderByRateDateDescSavedAtDesc(any());
    }

    @Test
    @DisplayName("findLastSavedAt: the saved-at stamp of the row written last")
    void findLastSavedAtReadsNewestStamp() {
        LocalDateTime stamp = LocalDateTime.of(2026, 12, 11, 9, 30);
        MarketCurrencyExchange lastWritten = new MarketCurrencyExchange(
                Currency.EUR, bd("45.10"), bd("45.80"), RATE_DATE);
        lastWritten.setSavedAt(stamp);
        when(repository.findTopByOrderBySavedAtDesc()).thenReturn(Optional.of(lastWritten));

        assertThat(service.findLastSavedAt()).contains(stamp);
    }

    @Test
    @DisplayName("findLastSavedAt: empty while no rate was ever saved")
    void findLastSavedAtEmptyWithoutData() {
        when(repository.findTopByOrderBySavedAtDesc()).thenReturn(Optional.empty());

        assertThat(service.findLastSavedAt()).isEmpty();
    }

    private static BigDecimal bd(String value) {
        return new BigDecimal(value);
    }
}
