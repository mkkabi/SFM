package com.dnu.sfm.dto;

/**
 * Bootstrap inflation estimate consumed by the home page "savings future
 * value" block. All rate fields are annual percentages (e.g. 12.85 for
 * +12.85% p.a.) exactly as produced by
 * {@link com.dnu.sfm.util.BootstrapInflationAnalysis.BootstrapReport}.
 *
 * @param sampleMeanPercent  point estimate of the average annual inflation
 *                           (the bootstrap {@code sampleMean}) - used as the
 *                           base scenario rate i in FV = PV(1+i)^n
 * @param lowerBoundPercent  lower percentile bound of the confidence interval -
 *                           the pessimistic scenario rate
 * @param upperBoundPercent  upper percentile bound of the confidence interval -
 *                           the optimistic scenario rate
 * @param standardErrorPercent bootstrap standard error of the mean
 * @param confidenceLevel    confidence level as a fraction (e.g. 0.95)
 * @param iterations         number of bootstrap resamples B
 * @param sampleSize         number of historical annual observations used
 * @param dataFromYear       first year of the historical window
 * @param dataToYear         last year of the historical window
 * @param dataSource         human-readable description of the input series,
 *                           shown on the page so the user knows what the
 *                           estimate is based on
 */
public record InflationEstimateDto(
        double sampleMeanPercent,
        double lowerBoundPercent,
        double upperBoundPercent,
        double standardErrorPercent,
        double confidenceLevel,
        int iterations,
        int sampleSize,
        int dataFromYear,
        int dataToYear,
        String dataSource) {
}
