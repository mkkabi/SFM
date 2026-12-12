package com.dnu.sfm.dto;

import com.dnu.sfm.model.Currency;
import com.dnu.sfm.model.MetalType;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * View-layer snapshot of the investment performance of one metal type valued
 * with the prices the user entered in "Settings &rarr; Set Metal Prices", for
 * the "Metal Performance (Your Prices)" block of the home screen: the holding
 * is valued at the user's latest saved price per gram, and the unrealized
 * gain/loss is reported in the very currency that price was provided in.
 *
 * <p>When the recorded purchase price per gram (the average cost basis of the
 * ADD movements) was provided in the same currency, no currency conversion is
 * applied at all; purchase costs recorded in a different currency are
 * converted at the current NBU exchange rate before averaging.</p>
 *
 * @param metalType                 metal the row describes (GOLD or SILVER)
 * @param valCode                   NBU banking-metal symbol code (XAU / XAG),
 *                                  kept for display parity with the NBU-based
 *                                  "Metal Performance" block
 * @param totalWeightGrams          weight currently held across all accounts
 *                                  of this metal, in grams (milligram
 *                                  precision)
 * @param priceCurrency             currency the user's price is denominated
 *                                  in; {@code null} when no price was entered
 *                                  for this metal yet
 * @param pricePerGram              latest user-entered price per gram in
 *                                  {@code priceCurrency}; {@code null} when
 *                                  no price was entered for this metal yet
 * @param priceEntryDate            date of entry the user typed in for that
 *                                  price (backdated entries are allowed)
 * @param priceSavedAt              when that price record was saved - the
 *                                  "prices last saved" indicator
 * @param avgPurchasePricePerGram   weighted average purchase price per gram
 *                                  expressed in {@code priceCurrency} (same
 *                                  currency: no conversion; foreign-currency
 *                                  purchases converted at the current NBU
 *                                  rate), or {@code null} when no purchase is
 *                                  recorded or a needed exchange rate is
 *                                  missing
 * @param costBasis                 {@code avgPurchasePricePerGram x
 *                                  totalWeightGrams} in {@code priceCurrency},
 *                                  or {@code null} when the average price is
 *                                  unknown
 * @param currentValue              current value of the holding at the user's
 *                                  price ({@code totalWeightGrams x
 *                                  pricePerGram}) in {@code priceCurrency}
 * @param unrealizedGainLoss        {@code currentValue - costBasis} in
 *                                  {@code priceCurrency}; positive = gain,
 *                                  negative = loss, or {@code null} when
 *                                  either side is unknown
 * @param unrealizedGainLossPercent the same gain/loss relative to the cost
 *                                  basis, in percent (positive = gain), or
 *                                  {@code null} when not computable
 * @param costConverted             {@code true} when at least one purchase was
 *                                  recorded in a currency other than
 *                                  {@code priceCurrency} and was converted at
 *                                  the current NBU rate; {@code false} means
 *                                  every recorded purchase price per gram was
 *                                  already provided in the same currency, so
 *                                  no conversion was needed
 */
public record MetalPerformanceUserDto(
        MetalType metalType,
        String valCode,
        BigDecimal totalWeightGrams,
        Currency priceCurrency,
        BigDecimal pricePerGram,
        LocalDate priceEntryDate,
        LocalDateTime priceSavedAt,
        BigDecimal avgPurchasePricePerGram,
        BigDecimal costBasis,
        BigDecimal currentValue,
        BigDecimal unrealizedGainLoss,
        BigDecimal unrealizedGainLossPercent,
        boolean costConverted
) {

    /**
     * Row for a held metal the user has not entered a price for yet: only the
     * identification and weight are known, every valuation field stays null.
     */
    public static MetalPerformanceUserDto withoutPrice(MetalType metalType,
                                                       String valCode,
                                                       BigDecimal totalWeightGrams) {
        return new MetalPerformanceUserDto(metalType, valCode, totalWeightGrams,
                null, null, null, null, null, null, null, null, null, false);
    }
}
