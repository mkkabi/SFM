package com.dnu.sfm.service.impl;

import com.dnu.sfm.dto.AnnualInflationPointDto;
import com.dnu.sfm.dto.AnnualInflationScatterSeriesDto;
import com.dnu.sfm.dto.InflationEstimateDto;
import com.dnu.sfm.dto.NbuAnnualInflationPointDto;
import com.dnu.sfm.dto.NbuInflationScatterSeriesDto;
import com.dnu.sfm.model.Currency;
import com.dnu.sfm.service.NbuInflationChartService;
import com.dnu.sfm.service.StatBureauInflationChartService;
import com.dnu.sfm.service.WorldBankInflationChartService;
import com.dnu.sfm.util.BootstrapInflationAnalysis;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Year;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Unit tests for the per-currency home page inflation estimate service. The
 * bootstrap {@code sampleMean} is deterministic (plain average of the input
 * series), so it is asserted exactly; the percentile bounds are random
 * variables, so they are asserted against the mathematically guaranteed range
 * [min(data), max(data)] of bootstrap means.
 */
@ExtendWith(MockitoExtension.class)
class InflationEstimateServiceImplTest {

    @Mock
    private NbuInflationChartService nbuInflationChartService;

    @Mock
    private WorldBankInflationChartService worldBankInflationChartService;

    @Mock
    private StatBureauInflationChartService statBureauInflationChartService;

    @InjectMocks
    private InflationEstimateServiceImpl service;

    private static NbuInflationScatterSeriesDto nbuSeries(int fromYear, List<Double> rates) {
        List<NbuAnnualInflationPointDto> points = new java.util.ArrayList<>();
        for (int i = 0; i < rates.size(); i++) {
            points.add(new NbuAnnualInflationPointDto(fromYear + i, rates.get(i),
                    NbuAnnualInflationPointDto.SOURCE_DATABASE));
        }
        return new NbuInflationScatterSeriesDto(
                InflationEstimateServiceImpl.HISTORY_WINDOW_YEARS,
                fromYear, fromYear + rates.size() - 1,
                points, List.of(), List.of(), List.of());
    }

    private static AnnualInflationScatterSeriesDto providerSeries(
            String currency, int fromYear, List<Double> rates) {
        List<AnnualInflationPointDto> points = new java.util.ArrayList<>();
        for (int i = 0; i < rates.size(); i++) {
            points.add(new AnnualInflationPointDto(fromYear + i, rates.get(i),
                    AnnualInflationPointDto.SOURCE_DATABASE));
        }
        return new AnnualInflationScatterSeriesDto(
                currency,
                InflationEstimateServiceImpl.HISTORY_WINDOW_YEARS,
                fromYear, fromYear + rates.size() - 1,
                points, List.of(), List.of(), List.of());
    }

    /** The UAH window must be clamped so no year before 2007 is ever requested. */
    @Test
    void uahUsesNbuSeriesWithWindowClampedToFirstNbuDataYear() {
        int expectedWindow = Math.min(
                InflationEstimateServiceImpl.HISTORY_WINDOW_YEARS,
                Year.now().getValue() - InflationEstimateServiceImpl.FIRST_NBU_DATA_YEAR);
        assertTrue(expectedWindow >= 1 && expectedWindow <= InflationEstimateServiceImpl.HISTORY_WINDOW_YEARS);

        when(nbuInflationChartService.getAnnualInflationScatterData(expectedWindow))
                .thenReturn(nbuSeries(2019, List.of(4.1, 5.0, 10.0, 26.6, 5.1)));

        InflationEstimateDto dto = service.getInflationEstimate(Currency.UAH);

        double[] data = {4.1, 5.0, 10.0, 26.6, 5.1};
        double expectedMean = Arrays.stream(data).sum() / data.length;

        assertAll(
                () -> verify(nbuInflationChartService).getAnnualInflationScatterData(expectedWindow),
                () -> assertEquals(5, dto.sampleSize()),
                () -> assertEquals(expectedMean, dto.sampleMeanPercent(), 1e-9),
                () -> assertEquals(2019, dto.dataFromYear()),
                () -> assertEquals(2023, dto.dataToYear()),
                () -> assertTrue(dto.dataSource().startsWith("NBU headline annual CPI")),
                () -> assertTrue(dto.lowerBoundPercent() >= 4.1 && dto.upperBoundPercent() <= 26.6)
        );
    }

    @Test
    void uahFallsBackToReferenceSeriesWhenNbuFails() {
        when(nbuInflationChartService.getAnnualInflationScatterData(
                Math.min(InflationEstimateServiceImpl.HISTORY_WINDOW_YEARS,
                        Year.now().getValue() - InflationEstimateServiceImpl.FIRST_NBU_DATA_YEAR)))
                .thenThrow(new IllegalStateException("NBU unreachable"));

        InflationEstimateDto dto = service.getInflationEstimate(Currency.UAH);

        double[] reference = BootstrapInflationAnalysis.UKRAINE_ANNUAL_CPI_2007_2025;
        double expectedMean = Arrays.stream(reference).sum() / reference.length;

        assertAll(
                () -> assertEquals(reference.length, dto.sampleSize()),
                () -> assertEquals(expectedMean, dto.sampleMeanPercent(), 1e-9),
                () -> assertEquals(2007, dto.dataFromYear()),
                () -> assertEquals(2025, dto.dataToYear()),
                () -> assertTrue(dto.dataSource().contains("reference series"))
        );
    }

    @Test
    void eurUsesWorldBankEuroAreaSeries() {
        when(worldBankInflationChartService.getAnnualInflationScatterData(
                InflationEstimateServiceImpl.HISTORY_WINDOW_YEARS))
                .thenReturn(providerSeries("EUR", 2021, List.of(2.6, 8.4, 5.4, 2.4, 2.3)));

        InflationEstimateDto dto = service.getInflationEstimate(Currency.EUR);

        assertAll(
                () -> assertEquals(5, dto.sampleSize()),
                () -> assertEquals((2.6 + 8.4 + 5.4 + 2.4 + 2.3) / 5, dto.sampleMeanPercent(), 1e-9),
                () -> assertEquals(2021, dto.dataFromYear()),
                () -> assertEquals(2025, dto.dataToYear()),
                () -> assertTrue(dto.dataSource().startsWith("World Bank annual CPI, Euro Area")),
                // the UAH path must stay untouched
                () -> verifyNoInteractions(nbuInflationChartService),
                () -> verifyNoInteractions(statBureauInflationChartService)
        );
    }

    @Test
    void usdUsesStatBureauUsSeries() {
        when(statBureauInflationChartService.getAnnualInflationScatterData(
                InflationEstimateServiceImpl.HISTORY_WINDOW_YEARS))
                .thenReturn(providerSeries("USD", 2021, List.of(4.7, 8.0, 4.1, 2.9, 2.9)));

        InflationEstimateDto dto = service.getInflationEstimate(Currency.USD);

        assertAll(
                () -> assertEquals(5, dto.sampleSize()),
                () -> assertEquals((4.7 + 8.0 + 4.1 + 2.9 + 2.9) / 5, dto.sampleMeanPercent(), 1e-9),
                () -> assertTrue(dto.dataSource().startsWith("StatBureau annual CPI, United States")),
                () -> verifyNoInteractions(nbuInflationChartService),
                () -> verifyNoInteractions(worldBankInflationChartService)
        );
    }

    /** EUR/USD have no offline fallback: no data means no estimate (null). */
    @Test
    void eurReturnsNullWhenWorldBankFails() {
        when(worldBankInflationChartService.getAnnualInflationScatterData(
                InflationEstimateServiceImpl.HISTORY_WINDOW_YEARS))
                .thenThrow(new IllegalStateException("World Bank unreachable"));

        assertNull(service.getInflationEstimate(Currency.EUR));
    }

    @Test
    void usdReturnsNullWhenTooFewUsableYears() {
        when(statBureauInflationChartService.getAnnualInflationScatterData(
                InflationEstimateServiceImpl.HISTORY_WINDOW_YEARS))
                .thenReturn(providerSeries("USD", 2024, List.of(2.9, 2.9)));

        assertNull(service.getInflationEstimate(Currency.USD));
    }

    @Test
    void estimatesAreCachedPerCurrencyWithinTtl() {
        NbuInflationChartService lazyNbu = mock(NbuInflationChartService.class);
        WorldBankInflationChartService lazyWorldBank = mock(WorldBankInflationChartService.class);
        StatBureauInflationChartService lazyStatBureau = mock(StatBureauInflationChartService.class);
        InflationEstimateServiceImpl lazy = new InflationEstimateServiceImpl(
                lazyNbu, lazyWorldBank, lazyStatBureau);

        when(lazyNbu.getAnnualInflationScatterData(
                Math.min(InflationEstimateServiceImpl.HISTORY_WINDOW_YEARS,
                        Year.now().getValue() - InflationEstimateServiceImpl.FIRST_NBU_DATA_YEAR)))
                .thenReturn(nbuSeries(2021, List.of(10.0, 26.6, 5.1, 12.0, 12.0)));
        when(lazyWorldBank.getAnnualInflationScatterData(
                InflationEstimateServiceImpl.HISTORY_WINDOW_YEARS))
                .thenReturn(providerSeries("EUR", 2021, List.of(2.6, 8.4, 5.4, 2.4, 2.3)));

        InflationEstimateDto uahFirst = lazy.getInflationEstimate(Currency.UAH);
        InflationEstimateDto uahSecond = lazy.getInflationEstimate(Currency.UAH);
        InflationEstimateDto eurFirst = lazy.getInflationEstimate(Currency.EUR);
        InflationEstimateDto eurSecond = lazy.getInflationEstimate(Currency.EUR);

        assertAll(
                () -> assertSame(uahFirst, uahSecond),
                () -> assertSame(eurFirst, eurSecond),
                () -> verify(lazyNbu, times(1)).getAnnualInflationScatterData(
                        Math.min(InflationEstimateServiceImpl.HISTORY_WINDOW_YEARS,
                                Year.now().getValue() - InflationEstimateServiceImpl.FIRST_NBU_DATA_YEAR)),
                () -> verify(lazyWorldBank, times(1)).getAnnualInflationScatterData(
                        InflationEstimateServiceImpl.HISTORY_WINDOW_YEARS)
        );
    }
}
