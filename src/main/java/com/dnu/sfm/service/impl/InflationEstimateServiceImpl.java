package com.dnu.sfm.service.impl;

import com.dnu.sfm.dto.AnnualInflationPointDto;
import com.dnu.sfm.dto.AnnualInflationScatterSeriesDto;
import com.dnu.sfm.dto.InflationEstimateDto;
import com.dnu.sfm.dto.NbuAnnualInflationPointDto;
import com.dnu.sfm.dto.NbuInflationScatterSeriesDto;
import com.dnu.sfm.model.Currency;
import com.dnu.sfm.service.InflationEstimateService;
import com.dnu.sfm.service.NbuInflationChartService;
import com.dnu.sfm.service.StatBureauInflationChartService;
import com.dnu.sfm.service.WorldBankInflationChartService;
import com.dnu.sfm.util.BootstrapInflationAnalysis;
import com.dnu.sfm.util.BootstrapInflationAnalysis.BootstrapReport;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Year;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.Map;
import java.util.Optional;

/**
 * Runs {@link BootstrapInflationAnalysis#analyze(double[], int, double)} on the
 * headline annual CPI series of the economy behind the selected currency:
 *
 * <ul>
 *   <li>UAH - NBU headline annual CPI, database-first with NBU StatService
 *       API fallback via {@link NbuInflationChartService}. NBU annual data
 *       does not exist before {@value #FIRST_NBU_DATA_YEAR}, so the window is
 *       clamped to never request (and never hit the API for) earlier years.</li>
 *   <li>EUR - World Bank annual CPI of the Euro Area via
 *       {@link WorldBankInflationChartService}.</li>
 *   <li>USD - StatBureau annual CPI of the United States via
 *       {@link StatBureauInflationChartService}.</li>
 * </ul>
 *
 * <p>Each chart service serves stored database rows first and pulls missing
 * years from its provider API. If fewer than {@link #MIN_SAMPLE_SIZE} usable
 * years remain, there is no cross-currency substitution: EUR and USD return no
 * estimate at all, and only UAH may fall back to the embedded Ukraine CPI
 * reference series of {@link BootstrapInflationAnalysis} (which is Ukrainian
 * data and therefore a valid stand-in for UAH only).</p>
 *
 * <p>Results are cached per currency for {@link #CACHE_TTL_MS}: the bootstrap
 * itself is cheap, but the first computation on a cold database may need up to
 * {@link #HISTORY_WINDOW_YEARS} remote calls per currency, which must not be
 * repeated on every page hit. Annual CPI data barely changes, so a longish TTL
 * is safe.</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class InflationEstimateServiceImpl implements InflationEstimateService {

    /** How many past years of headline annual CPI feed the bootstrap sample. */
    static final int HISTORY_WINDOW_YEARS = 20;

    /** First year for which NBU annual CPI data exists. */
    static final int FIRST_NBU_DATA_YEAR = 2007;

    /** Minimum usable observations for a live-data estimate. */
    static final int MIN_SAMPLE_SIZE = 5;

    /** Bootstrap resamples B and confidence level, matching the util's demo. */
    static final int BOOTSTRAP_ITERATIONS = 100_000;
    static final double CONFIDENCE_LEVEL = 0.95;

    /** In-memory cache TTL in milliseconds (10 minutes). */
    static final long CACHE_TTL_MS = 10 * 60 * 1000L;

    private final NbuInflationChartService nbuInflationChartService;
    private final WorldBankInflationChartService worldBankInflationChartService;
    private final StatBureauInflationChartService statBureauInflationChartService;

    /** Per-currency cache; guarded by synchronization on {@code this}. */
    private final Map<Currency, Optional<InflationEstimateDto>> cache = new EnumMap<>(Currency.class);
    private final Map<Currency, Long> cachedAtEpochMs = new EnumMap<>(Currency.class);

    @Override
    public InflationEstimateDto getInflationEstimate(Currency currency) {
        if (currency == null) {
            throw new IllegalArgumentException("currency must not be null");
        }

        synchronized (this) {
            Long at = cachedAtEpochMs.get(currency);
            Optional<InflationEstimateDto> cached = cache.get(currency);
            if (cached != null && at != null && System.currentTimeMillis() - at < CACHE_TTL_MS) {
                return cached.orElse(null);
            }

            Optional<InflationEstimateDto> estimate = Optional.ofNullable(computeEstimate(currency));
            cache.put(currency, estimate);
            cachedAtEpochMs.put(currency, System.currentTimeMillis());
            return estimate.orElse(null);
        }
    }

    /**
     * Dispatches to the chart service of the currency's own economy and feeds
     * the resolved series through the bootstrap. Never throws: a failing
     * source degrades to {@code null} (UAH: to the embedded reference series).
     */
    private InflationEstimateDto computeEstimate(Currency currency) {
        try {
            switch (currency) {
                case UAH: {
                    // NBU annual CPI starts in 2007: clamp the window so no
                    // year (and therefore no API call) ever precedes it.
                    int window = Math.min(
                            HISTORY_WINDOW_YEARS,
                            Year.now().getValue() - FIRST_NBU_DATA_YEAR);
                    NbuInflationScatterSeriesDto series =
                            nbuInflationChartService.getAnnualInflationScatterData(window);

                    if (series != null && series.points().size() >= MIN_SAMPLE_SIZE) {
                        double[] rates = series.points().stream()
                                .mapToDouble(NbuAnnualInflationPointDto::ratePercent)
                                .toArray();
                        return analyze(currency, rates, series.fromYear(), series.toYear(),
                                "NBU headline annual CPI (Dec-to-Dec), " + series.fromYear()
                                        + "-" + series.toYear() + ", " + rates.length + " observations");
                    }
                    log.warn("Live NBU series has fewer than {} usable years (got {}) - using the embedded reference series",
                            MIN_SAMPLE_SIZE, series == null ? 0 : series.points().size());
                    return estimateFromUkraineReferenceSeries();
                }
                case EUR: {
                    AnnualInflationScatterSeriesDto series =
                            worldBankInflationChartService.getAnnualInflationScatterData(HISTORY_WINDOW_YEARS);
                    if (series != null && series.points().size() >= MIN_SAMPLE_SIZE) {
                        double[] rates = series.points().stream()
                                .mapToDouble(AnnualInflationPointDto::ratePercent)
                                .toArray();
                        return analyze(currency, rates, series.fromYear(), series.toYear(),
                                "World Bank annual CPI, Euro Area (FP.CPI.TOTL.ZG), " + series.fromYear()
                                        + "-" + series.toYear() + ", " + rates.length + " observations");
                    }
                    log.warn("World Bank series for EUR has fewer than {} usable years (got {}) - no estimate",
                            MIN_SAMPLE_SIZE, series == null ? 0 : series.points().size());
                    return null;
                }
                case USD: {
                    AnnualInflationScatterSeriesDto series =
                            statBureauInflationChartService.getAnnualInflationScatterData(HISTORY_WINDOW_YEARS);
                    if (series != null && series.points().size() >= MIN_SAMPLE_SIZE) {
                        double[] rates = series.points().stream()
                                .mapToDouble(AnnualInflationPointDto::ratePercent)
                                .toArray();
                        return analyze(currency, rates, series.fromYear(), series.toYear(),
                                "StatBureau annual CPI, United States (Dec-to-Dec), " + series.fromYear()
                                        + "-" + series.toYear() + ", " + rates.length + " observations");
                    }
                    log.warn("StatBureau series for USD has fewer than {} usable years (got {}) - no estimate",
                            MIN_SAMPLE_SIZE, series == null ? 0 : series.points().size());
                    return null;
                }
                default:
                    return null;
            }
        } catch (Exception ex) {
            log.warn("Failed to resolve {} annual inflation ({})", currency, ex.getMessage());
            if (currency == Currency.UAH) {
                return estimateFromUkraineReferenceSeries();
            }
            return null;
        }
    }

    /** Shared bootstrap step: rates are annual percentages. */
    private InflationEstimateDto analyze(Currency currency, double[] rates,
                                         int fromYear, int toYear, String dataSource) {
        BootstrapReport report = BootstrapInflationAnalysis.analyze(
                rates, BOOTSTRAP_ITERATIONS, CONFIDENCE_LEVEL);

        log.info("Inflation estimate for {}: mean {}%, 95% CI [{}, {}] ({}), {} years",
                currency,
                String.format("%.2f", report.sampleMean()),
                String.format("%.2f", report.lowerBound()),
                String.format("%.2f", report.upperBound()),
                dataSource,
                rates.length);

        return new InflationEstimateDto(
                report.sampleMean(),
                report.lowerBound(),
                report.upperBound(),
                report.standardError(),
                report.confidenceLevel(),
                report.iterations(),
                report.sampleSize(),
                fromYear,
                toYear,
                dataSource
        );
    }

    /**
     * Offline fallback for UAH only: bootstrap over the embedded Ukraine CPI
     * series. Ukrainian data must never stand in for EUR or USD.
     */
    private InflationEstimateDto estimateFromUkraineReferenceSeries() {
        double[] rates = Arrays.copyOf(
                BootstrapInflationAnalysis.UKRAINE_ANNUAL_CPI_2007_2025,
                BootstrapInflationAnalysis.UKRAINE_ANNUAL_CPI_2007_2025.length);

        return analyze(Currency.UAH, rates, 2007, 2025,
                "Embedded reference series: Ukraine headline annual CPI, "
                        + rates.length + " years (offline fallback)");
    }
}
