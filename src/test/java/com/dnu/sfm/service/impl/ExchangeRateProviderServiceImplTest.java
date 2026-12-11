package com.dnu.sfm.service.impl;

import com.dnu.sfm.client.NbuExchangeRateClient;
import com.dnu.sfm.model.ExchangeRate;
import com.dnu.sfm.model.NbuExchangeRate;
import com.dnu.sfm.repository.NbuExchangeRateRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Verifies the persistence-first exchange rate flow: stored rows are served
 * without any remote call (walking back over weekends/holidays), the NBU API
 * is only queried when the database has nothing usable and the fetched
 * payload is upserted, and the newest persisted rates are the offline last
 * resort when the API is unreachable.
 */
@ExtendWith(MockitoExtension.class)
class ExchangeRateProviderServiceImplTest {

    private static final LocalDate MONDAY = LocalDate.of(2026, 12, 7);
    private static final LocalDate FRIDAY = LocalDate.of(2026, 12, 4);

    @Mock
    private NbuExchangeRateRepository exchangeRateRepository;

    @Mock
    private NbuExchangeRateClient nbuClient;

    @InjectMocks
    private ExchangeRateProviderServiceImpl service;

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private static NbuExchangeRate entity(LocalDate date, String valCode, String rate) {
        return new NbuExchangeRate(date, valCode, 840, "Тестова валюта", new BigDecimal(rate));
    }

    private static ExchangeRate apiDto(LocalDate date, String valCode, String rate) {
        return new ExchangeRate(840, "Тестова валюта",
                rate != null ? new BigDecimal(rate) : null, valCode, date, null);
    }

    private static List<NbuExchangeRate> usdEurSheet(LocalDate date, String usdRate, String eurRate) {
        return List.of(entity(date, "USD", usdRate), entity(date, "EUR", eurRate));
    }

    private static List<ExchangeRate> usdEurApiSheet(LocalDate date, String usdRate, String eurRate) {
        return List.of(apiDto(date, "USD", usdRate), apiDto(date, "EUR", eurRate));
    }

    // ------------------------------------------------------------------
    // Database-first behaviour
    // ------------------------------------------------------------------

    @Test
    @DisplayName("Rates stored for the requested date are served without any API call")
    void persistedRatesAreUsedWithoutApiCall() {
        when(exchangeRateRepository.findByRateDate(MONDAY))
                .thenReturn(usdEurSheet(MONDAY, "41.9257", "48.7312"));

        Map<String, BigDecimal> rates = service.getEffectiveRatesForDate(MONDAY);

        assertThat(rates)
                .containsEntry("USD", new BigDecimal("41.9257"))
                .containsEntry("EUR", new BigDecimal("48.7312"));
        verify(nbuClient, never()).getRatesForDate(any());
        verify(exchangeRateRepository, never()).saveAll(anyList());
    }

    @Test
    @DisplayName("Persisted rates walk back over the weekend without any API call")
    void persistedRatesWalkBackOverWeekend() {
        LocalDate sunday = MONDAY.minusDays(1);
        LocalDate saturday = MONDAY.minusDays(2);

        when(exchangeRateRepository.findByRateDate(MONDAY)).thenReturn(Collections.emptyList());
        when(exchangeRateRepository.findByRateDate(sunday)).thenReturn(Collections.emptyList());
        when(exchangeRateRepository.findByRateDate(saturday))
                .thenReturn(usdEurSheet(FRIDAY, "41.9000", "48.7000"));

        Map<String, BigDecimal> rates = service.getEffectiveRatesForDate(MONDAY);

        assertThat(rates)
                .containsEntry("USD", new BigDecimal("41.9000"))
                .containsEntry("EUR", new BigDecimal("48.7000"));
        verify(nbuClient, never()).getRatesForDate(any());
    }

    @Test
    @DisplayName("A second lookup of the same date is answered from the in-memory cache")
    void inMemoryCacheAvoidsRepeatLookups() {
        when(exchangeRateRepository.findByRateDate(MONDAY))
                .thenReturn(usdEurSheet(MONDAY, "41.9257", "48.7312"));

        service.getEffectiveRatesForDate(MONDAY);
        Map<String, BigDecimal> second = service.getEffectiveRatesForDate(MONDAY);

        assertThat(second).containsEntry("USD", new BigDecimal("41.9257"));
        verify(exchangeRateRepository, times(1)).findByRateDate(MONDAY);
        verify(nbuClient, never()).getRatesForDate(any());
    }

    // ------------------------------------------------------------------
    // API refresh + persistence
    // ------------------------------------------------------------------

    @Test
    @DisplayName("Missing rates are fetched from the NBU API and persisted, all currencies kept")
    void missingRatesAreFetchedAndPersisted() {
        when(exchangeRateRepository.findByRateDate(MONDAY)).thenReturn(Collections.emptyList());
        when(exchangeRateRepository.findByRateDateBetween(MONDAY, MONDAY))
                .thenReturn(Collections.emptyList());
        when(nbuClient.getRatesForDate(MONDAY)).thenReturn(List.of(
                apiDto(MONDAY, "USD", "41.9257"),
                apiDto(MONDAY, "EUR", "48.7312"),
                apiDto(MONDAY, "GBP", "53.1000")));

        Map<String, BigDecimal> rates = service.getEffectiveRatesForDate(MONDAY);

        assertThat(rates)
                .containsEntry("USD", new BigDecimal("41.9257"))
                .containsEntry("EUR", new BigDecimal("48.7312"));

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<NbuExchangeRate>> captor = ArgumentCaptor.forClass(List.class);
        verify(exchangeRateRepository).saveAll(captor.capture());
        // every currency of the payload is persisted, GBP included
        assertThat(captor.getValue())
                .extracting(NbuExchangeRate::getValCode)
                .containsExactlyInAnyOrder("USD", "EUR", "GBP");
        assertThat(captor.getValue())
                .allSatisfy(row -> assertThat(row.getRateDate()).isEqualTo(MONDAY));
    }

    @Test
    @DisplayName("API walk-back over a weekend persists the effective (published) rate date")
    void apiWalksBackAndPersistsEffectiveDate() {
        when(exchangeRateRepository.findByRateDate(MONDAY)).thenReturn(Collections.emptyList());
        when(exchangeRateRepository.findByRateDate(MONDAY.minusDays(1)))
                .thenReturn(Collections.emptyList());
        when(nbuClient.getRatesForDate(MONDAY)).thenReturn(Collections.emptyList());
        when(nbuClient.getRatesForDate(MONDAY.minusDays(1)))
                .thenReturn(usdEurApiSheet(FRIDAY, "41.9000", "48.7000"));
        when(exchangeRateRepository.findByRateDateBetween(FRIDAY, FRIDAY))
                .thenReturn(Collections.emptyList());

        Map<String, BigDecimal> rates = service.getEffectiveRatesForDate(MONDAY);

        assertThat(rates).containsEntry("USD", new BigDecimal("41.9000"));
        verify(nbuClient, times(2)).getRatesForDate(any());

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<NbuExchangeRate>> captor = ArgumentCaptor.forClass(List.class);
        verify(exchangeRateRepository).saveAll(captor.capture());
        assertThat(captor.getValue())
                .allSatisfy(row -> assertThat(row.getRateDate()).isEqualTo(FRIDAY));
    }

    @Test
    @DisplayName("Upsert updates stored rows in place and inserts unseen currencies")
    void upsertKeepsExistingRowIdentity() {
        NbuExchangeRate storedUsd = entity(MONDAY, "USD", "41.0000");

        when(exchangeRateRepository.findByRateDate(MONDAY)).thenReturn(Collections.emptyList());
        when(exchangeRateRepository.findByRateDateBetween(MONDAY, MONDAY))
                .thenReturn(List.of(storedUsd));
        when(nbuClient.getRatesForDate(MONDAY)).thenReturn(List.of(
                apiDto(MONDAY, "USD", "41.9257"),
                apiDto(MONDAY, "EUR", "48.7312")));

        Map<String, BigDecimal> rates = service.getEffectiveRatesForDate(MONDAY);

        assertThat(rates).containsEntry("USD", new BigDecimal("41.9257"));

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<NbuExchangeRate>> captor = ArgumentCaptor.forClass(List.class);
        verify(exchangeRateRepository).saveAll(captor.capture());

        // the stored USD row keeps its identity and is updated with the fresh rate
        assertThat(captor.getValue()).hasSize(2);
        NbuExchangeRate savedUsd = captor.getValue().stream()
                .filter(row -> "USD".equals(row.getValCode()))
                .findFirst().orElseThrow();
        assertThat(savedUsd).isSameAs(storedUsd);
        assertThat(savedUsd.getRate()).isEqualByComparingTo("41.9257");
    }

    @Test
    @DisplayName("Invalid API rows (no currency code, non-positive rate) are not persisted")
    void invalidApiRowsAreDropped() {
        when(exchangeRateRepository.findByRateDate(MONDAY)).thenReturn(Collections.emptyList());
        when(exchangeRateRepository.findByRateDateBetween(MONDAY, MONDAY))
                .thenReturn(Collections.emptyList());
        when(nbuClient.getRatesForDate(MONDAY)).thenReturn(List.of(
                apiDto(MONDAY, "USD", "41.9257"),
                apiDto(MONDAY, "EUR", "48.7312"),
                new ExchangeRate(840, "Муштра", BigDecimal.ZERO, "", MONDAY, null),
                apiDto(MONDAY, "XXX", null)));

        service.getEffectiveRatesForDate(MONDAY);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<NbuExchangeRate>> captor = ArgumentCaptor.forClass(List.class);
        verify(exchangeRateRepository).saveAll(captor.capture());
        assertThat(captor.getValue())
                .extracting(NbuExchangeRate::getValCode)
                .containsExactlyInAnyOrder("USD", "EUR");
    }

    // ------------------------------------------------------------------
    // Offline last-resort fallback
    // ------------------------------------------------------------------

    @Test
    @DisplayName("API outage falls back to the newest persisted USD/EUR rates")
    void apiFailureFallsBackToNewestPersistedRates() {
        when(exchangeRateRepository.findByRateDate(any())).thenReturn(Collections.emptyList());
        when(nbuClient.getRatesForDate(any())).thenThrow(new IllegalStateException("connection refused"));
        when(exchangeRateRepository.findTopByValCodeAndRateDateLessThanEqualOrderByRateDateDesc("USD", MONDAY))
                .thenReturn(Optional.of(entity(FRIDAY, "USD", "41.9000")));
        when(exchangeRateRepository.findTopByValCodeAndRateDateLessThanEqualOrderByRateDateDesc("EUR", MONDAY))
                .thenReturn(Optional.of(entity(FRIDAY, "EUR", "48.7000")));

        Map<String, BigDecimal> rates = service.getEffectiveRatesForDate(MONDAY);

        assertThat(rates)
                .containsEntry("USD", new BigDecimal("41.9000"))
                .containsEntry("EUR", new BigDecimal("48.7000"));
        verify(nbuClient, times(5)).getRatesForDate(any());
    }

    @Test
    @DisplayName("Nothing stored anywhere throws the same IllegalStateException as before")
    void noRatesAnywhereThrows() {
        when(exchangeRateRepository.findByRateDate(any())).thenReturn(Collections.emptyList());
        when(nbuClient.getRatesForDate(any())).thenThrow(new IllegalStateException("connection refused"));
        when(exchangeRateRepository.findTopByValCodeAndRateDateLessThanEqualOrderByRateDateDesc(anyString(), any()))
                .thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.getEffectiveRatesForDate(MONDAY))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Unable to retrieve valid exchange rates");
    }

    // ------------------------------------------------------------------
    // Full rate sheet (home page widget)
    // ------------------------------------------------------------------

    @Test
    @DisplayName("Full rate sheet is served from persisted rows mapped back to DTOs")
    void fullRateSheetServedFromDatabase() {
        List<NbuExchangeRate> stored = List.of(
                entity(MONDAY, "USD", "41.9257"),
                entity(MONDAY, "EUR", "48.7312"),
                entity(MONDAY, "PLN", "10.5500"));
        when(exchangeRateRepository.findByRateDate(MONDAY)).thenReturn(stored);

        List<ExchangeRate> sheet = service.getFullRateSheetForDate(MONDAY);

        assertThat(sheet).hasSize(3);
        assertThat(sheet)
                .extracting(ExchangeRate::getCurrencyCode)
                .containsExactlyInAnyOrder("USD", "EUR", "PLN");
        assertThat(sheet.getFirst().getRate()).isEqualByComparingTo("41.9257");
        assertThat(sheet.getFirst().getExchangeDate()).isEqualTo(MONDAY);
        verify(nbuClient, never()).getRatesForDate(any());
    }

    @Test
    @DisplayName("Full rate sheet falls back to the API and persists when nothing is stored")
    void fullRateSheetFallsBackToApiAndPersists() {
        when(exchangeRateRepository.findByRateDate(MONDAY)).thenReturn(Collections.emptyList());
        when(exchangeRateRepository.findByRateDateBetween(MONDAY, MONDAY))
                .thenReturn(Collections.emptyList());
        when(nbuClient.getRatesForDate(MONDAY)).thenReturn(List.of(
                apiDto(MONDAY, "USD", "41.9257"),
                apiDto(MONDAY, "EUR", "48.7312")));

        List<ExchangeRate> sheet = service.getFullRateSheetForDate(MONDAY);

        assertThat(sheet)
                .extracting(ExchangeRate::getCurrencyCode)
                .containsExactlyInAnyOrder("USD", "EUR");
        verify(exchangeRateRepository).saveAll(anyList());
    }

    @Test
    @DisplayName("A null date defaults to today")
    void nullDateDefaultsToToday() {
        LocalDate today = LocalDate.now();
        when(exchangeRateRepository.findByRateDate(today))
                .thenReturn(usdEurSheet(today, "41.9257", "48.7312"));

        Map<String, BigDecimal> rates = service.getEffectiveRatesForDate(null);

        assertThat(rates).containsKeys("USD", "EUR");
        verify(exchangeRateRepository).findByRateDate(eq(today));
    }
}
