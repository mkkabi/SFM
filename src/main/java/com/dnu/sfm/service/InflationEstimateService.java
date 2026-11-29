package com.dnu.sfm.service;

import com.dnu.sfm.dto.InflationEstimateDto;
import com.dnu.sfm.model.Currency;

/**
 * Produces the bootstrap inflation estimates that drive the home page
 * "savings future value" block. Each application currency is estimated from
 * its own economy's headline annual CPI series - never from another
 * currency's data:
 *
 * <ul>
 *   <li>{@link Currency#UAH} - NBU annual inflation
 *       ({@code NbuInflationChartService})</li>
 *   <li>{@link Currency#EUR} - World Bank annual inflation of the Euro Area
 *       ({@code WorldBankInflationChartService})</li>
 *   <li>{@link Currency#USD} - StatBureau annual inflation of the United
 *       States ({@code StatBureauInflationChartService})</li>
 * </ul>
 *
 * <p>Every source serves stored database rows first and transparently pulls
 * missing years from its provider API (via the corresponding client classes).
 * The estimate itself is computed by
 * {@link com.dnu.sfm.util.BootstrapInflationAnalysis} over the historical
 * annual rates.</p>
 */
public interface InflationEstimateService {

    /**
     * The current bootstrap estimate for the given currency. Results are
     * cached for a short time so that repeated page loads stay fast even when
     * the first computation has to reach a provider API.
     *
     * @param currency the currency whose economy's inflation is estimated
     * @return the estimate, or {@code null} when no reliable series could be
     *         resolved for this currency (provider API unreachable and too few
     *         stored years); unlike the UAH series, EUR and USD have no
     *         offline fallback, so a {@code null} result must be surfaced to
     *         the user instead of silently substituting another economy's data
     */
    InflationEstimateDto getInflationEstimate(Currency currency);
}
