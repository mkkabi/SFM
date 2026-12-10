package com.dnu.sfm.dto;

import com.dnu.sfm.model.MetalType;

import java.math.BigDecimal;

/**
 * View-layer snapshot of the investment performance of one metal type across
 * all precious metal accounts, for the "Metal Performance" block of the home
 * screen: the average purchase price per gram of the currently held metal
 * (average cost method) and the unrealized gain/loss of the holding valued at
 * the current NBU accounting price.
 *
 * @param metalType                 metal the row describes (GOLD or SILVER)
 * @param valCode                   NBU banking-metal symbol code used to look
 *                                  up the price (XAU for gold, XAG for silver)
 * @param totalWeightGrams          weight currently held across all accounts of
 *                                  this metal, in grams (milligram precision)
 * @param avgPurchasePricePerGramUah weighted average purchase price per gram in
 *                                  UAH (all ADD movements, converted to UAH at
 *                                  the current NBU exchange rate when recorded
 *                                  in a foreign currency), or {@code null} when
 *                                  no purchase is recorded or an exchange rate
 *                                  is missing
 * @param costBasisUah              {@code avgPurchasePricePerGramUah x
 *                                  totalWeightGrams} - the average-cost basis
 *                                  of the currently held grams in UAH, or
 *                                  {@code null} when the average price is
 *                                  unknown
 * @param currentValueUah           current NBU value of the holding (weight x
 *                                  latest accounting price per gram), or
 *                                  {@code null} when no price is stored
 * @param unrealizedGainLossUah     {@code currentValueUah - costBasisUah};
 *                                  positive = gain, negative = loss, or
 *                                  {@code null} when either side is unknown
 * @param unrealizedGainLossPercent the same gain/loss relative to the cost
 *                                  basis, in percent (positive = gain), or
 *                                  {@code null} when not computable
 */
public record MetalPerformanceDto(
        MetalType metalType,
        String valCode,
        BigDecimal totalWeightGrams,
        BigDecimal avgPurchasePricePerGramUah,
        BigDecimal costBasisUah,
        BigDecimal currentValueUah,
        BigDecimal unrealizedGainLossUah,
        BigDecimal unrealizedGainLossPercent
) {}
