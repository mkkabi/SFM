package com.dnu.sfm.service.impl;

import com.dnu.sfm.client.NbuMetalPriceClient;
import com.dnu.sfm.dto.NbuMetalPriceRecordDto;
import com.dnu.sfm.model.NbuMetalPrice;
import com.dnu.sfm.repository.NbuMetalPriceRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Verifies the metal price ingestion: one remote fetch per NBU banking metal,
 * invalid records filtered out, bulk upsert by (price date, val code) with
 * in-place updates, and the day-granular staleness logic that keeps the home
 * page prices current without re-calling the API when data is already fresh.
 */
@ExtendWith(MockitoExtension.class)
class NbuMetalPriceServiceImplTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 6);

    @Mock
    private NbuMetalPriceRepository metalPriceRepository;

    @Mock
    private NbuMetalPriceClient nbuMetalPriceClient;

    @InjectMocks
    private NbuMetalPriceServiceImpl service;

    private static NbuMetalPriceRecordDto dto(String valCode, String date, String ratePerUnit) {
        return new NbuMetalPriceRecordDto(
                LocalDate.parse(date), 959, valCode, "Золото", "Gold",
                new BigDecimal(ratePerUnit), 1, new BigDecimal(ratePerUnit),
                "3", null, null);
    }

    @Test
    @DisplayName("fetchFromNbu queries every banking metal once and converts valid rows")
    void fetchQueriesEveryMetalAndFiltersInvalidRows() {
        when(nbuMetalPriceClient.getMetalPrices(anyString(), any(), any())).thenAnswer(inv ->
                "XAU".equals(inv.getArgument(0))
                        ? List.of(
                                dto("XAU", "2026-12-05", "164104.12"),
                                // invalid: zero price must be dropped
                                new NbuMetalPriceRecordDto(LocalDate.parse("2026-12-06"), 959, "XAU",
                                        "Золото", "Gold", BigDecimal.ZERO, 1, BigDecimal.ZERO,
                                        "3", null, null))
                        : List.of(dto(inv.getArgument(0), "2026-12-06", "100.00")));

        List<NbuMetalPrice> entities = service.fetchFromNbu(TODAY.minusDays(7), TODAY);

        verify(nbuMetalPriceClient).getMetalPrices("XAU", TODAY.minusDays(7), TODAY);
        verify(nbuMetalPriceClient).getMetalPrices("XAG", TODAY.minusDays(7), TODAY);
        verify(nbuMetalPriceClient).getMetalPrices("XPT", TODAY.minusDays(7), TODAY);
        verify(nbuMetalPriceClient).getMetalPrices("XPD", TODAY.minusDays(7), TODAY);

        // 1 valid row per non-gold metal + 1 valid gold row, invalid gold row filtered
        assertThat(entities).hasSize(4);
        assertThat(entities.stream().filter(e -> "XAU".equals(e.getValCode()))).hasSize(1);
    }

    @Test
    @DisplayName("upsertRecords inserts every row when the window is empty")
    void upsertInsertsNewRows() {
        List<NbuMetalPrice> entities = List.of(
                new NbuMetalPrice(LocalDate.parse("2026-12-06"), "XAU", 959, "Золото", "Gold",
                        new BigDecimal("168092.68"), 1, null),
                new NbuMetalPrice(LocalDate.parse("2026-12-06"), "XAG", 961, "Срібло", "Silver",
                        new BigDecimal("2084.16"), 1, null));

        when(metalPriceRepository.findByPriceDateBetween(any(), any())).thenReturn(List.of());

        int processed = service.upsertRecords(entities);

        assertThat(processed).isEqualTo(2);
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<NbuMetalPrice>> captor = ArgumentCaptor.forClass(List.class);
        verify(metalPriceRepository).saveAll(captor.capture());
        assertThat(captor.getValue()).hasSize(2);
    }

    @Test
    @DisplayName("upsertRecords updates an existing (date, valcode) row in place instead of duplicating it")
    void upsertUpdatesExistingRowInPlace() {
        NbuMetalPrice existing = new NbuMetalPrice(LocalDate.parse("2026-12-05"), "XAU", 959,
                "Золото", "Gold", new BigDecimal("164104.12"), 1, null);
        existing.setId(42L);
        NbuMetalPrice incoming = new NbuMetalPrice(LocalDate.parse("2026-12-05"), "XAU", 959,
                "Золото", "Gold", new BigDecimal("168092.68"), 1, LocalDate.parse("2026-12-03"));

        when(metalPriceRepository.findByPriceDateBetween(any(), any())).thenReturn(List.of(existing));

        int processed = service.upsertRecords(List.of(incoming));

        assertThat(processed).isEqualTo(1);
        assertThat(existing.getRatePerUnit()).isEqualByComparingTo("168092.6800");
        assertThat(existing.getCalcDate()).isEqualTo(LocalDate.parse("2026-12-03"));
        assertThat(existing.getId()).isEqualTo(42L); // same entity updated, not replaced

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<NbuMetalPrice>> captor = ArgumentCaptor.forClass(List.class);
        verify(metalPriceRepository).saveAll(captor.capture());
        assertThat(captor.getValue()).containsExactly(existing);
    }

    @Test
    @DisplayName("refreshCurrentPrices fetches a 14-day window on first run (empty database)")
    void refreshFetchesInitialWindowWhenDatabaseEmpty() {
        when(metalPriceRepository.findTopByOrderByPriceDateDesc()).thenReturn(Optional.empty());
        when(nbuMetalPriceClient.getMetalPrices(anyString(), any(), any()))
                .thenReturn(List.of(dto("XAU", "2026-12-06", "168092.68")));
        when(metalPriceRepository.findByPriceDateBetween(any(), any())).thenReturn(List.of());

        int ingested = service.refreshCurrentPrices(TODAY);

        // one record per banking metal (four metals in total)
        assertThat(ingested).isEqualTo(4);
        verify(nbuMetalPriceClient).getMetalPrices("XAU", TODAY.minusDays(14), TODAY);
        verify(metalPriceRepository).saveAll(anyList());
    }

    @Test
    @DisplayName("refreshCurrentPrices skips the remote fetch when today's prices are already stored")
    void refreshSkipsWhenCurrent() {
        when(metalPriceRepository.findTopByOrderByPriceDateDesc())
                .thenReturn(Optional.of(new NbuMetalPrice(TODAY, "XAU", 959, null, null,
                        new BigDecimal("168092.68"), 1, null)));

        int ingested = service.refreshCurrentPrices(TODAY);

        assertThat(ingested).isZero();
        verify(nbuMetalPriceClient, never()).getMetalPrices(anyString(), any(), any());
        verify(metalPriceRepository, never()).saveAll(anyList());
    }

    @Test
    @DisplayName("refreshCurrentPrices fills only the gap when stored history is stale")
    void refreshFetchesOnlyTheGapWhenStale() {
        LocalDate latestStored = TODAY.minusDays(3);
        when(metalPriceRepository.findTopByOrderByPriceDateDesc())
                .thenReturn(Optional.of(new NbuMetalPrice(latestStored, "XAU", 959, null, null,
                        new BigDecimal("164104.12"), 1, null)));
        when(nbuMetalPriceClient.getMetalPrices(anyString(), any(), any()))
                .thenReturn(List.of(dto("XAU", TODAY.toString(), "168092.68")));
        when(metalPriceRepository.findByPriceDateBetween(any(), any())).thenReturn(List.of());

        service.refreshCurrentPrices(TODAY);

        // one day of overlap with the stored history so late revisions are picked up
        verify(nbuMetalPriceClient).getMetalPrices("XAU", latestStored.minusDays(1), TODAY);
    }

    @Test
    @DisplayName("getLatestPrices returns all metals stored on the newest rate date")
    void latestPricesComeFromNewestStoredDate() {
        LocalDate latest = LocalDate.parse("2026-12-06");
        List<NbuMetalPrice> stored = List.of(
                new NbuMetalPrice(latest, "XAU", 959, null, null, new BigDecimal("168092.68"), 1, null),
                new NbuMetalPrice(latest, "XAG", 961, null, null, new BigDecimal("2084.16"), 1, null));

        when(metalPriceRepository.findTopByOrderByPriceDateDesc())
                .thenReturn(Optional.of(new NbuMetalPrice(latest, "XAU", 959, null, null,
                        new BigDecimal("168092.68"), 1, null)));
        when(metalPriceRepository.findByPriceDate(latest)).thenReturn(stored);

        assertThat(service.getLatestPrices()).isEqualTo(stored);
    }

    @Test
    @DisplayName("getLatestPrices falls back to per-metal lookups on ragged histories")
    void latestPricesFallBackToPerMetalLookup() {
        NbuMetalPrice gold = new NbuMetalPrice(LocalDate.parse("2026-12-06"), "XAU", 959, null, null,
                new BigDecimal("168092.68"), 1, null);
        NbuMetalPrice silver = new NbuMetalPrice(LocalDate.parse("2026-12-04"), "XAG", 961, null, null,
                new BigDecimal("2084.16"), 1, null);

        when(metalPriceRepository.findTopByOrderByPriceDateDesc()).thenReturn(Optional.empty());
        when(metalPriceRepository.findTopByValCodeOrderByPriceDateDesc("XAU")).thenReturn(Optional.of(gold));
        when(metalPriceRepository.findTopByValCodeOrderByPriceDateDesc("XAG")).thenReturn(Optional.of(silver));
        when(metalPriceRepository.findTopByValCodeOrderByPriceDateDesc("XPT")).thenReturn(Optional.empty());
        when(metalPriceRepository.findTopByValCodeOrderByPriceDateDesc("XPD")).thenReturn(Optional.empty());

        assertThat(service.getLatestPrices()).containsExactly(gold, silver);
    }
}
