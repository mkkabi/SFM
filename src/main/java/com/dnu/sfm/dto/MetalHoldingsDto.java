package com.dnu.sfm.dto;

import com.dnu.sfm.model.MetalType;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * View-layer snapshot of the total metal holdings of one metal type across all
 * precious metal accounts, valued at the current NBU accounting price.
 *
 * @param metalType        metal the row describes (GOLD or SILVER)
 * @param valCode          NBU banking-metal symbol code used to look up the
 *                         price (XAU for gold, XAG for silver)
 * @param totalWeightGrams sum of {@code totalWeightGrams} over all accounts
 *                         holding this metal, in grams (milligram precision)
 * @param pricePerGramUah  current NBU accounting price per gram in UAH, or
 *                         {@code null} when no price is stored for the metal
 * @param valueInUah       {@code totalWeightGrams x pricePerGramUah} rounded to
 *                         2 decimals, or {@code null} when the price is missing
 * @param priceDate        rate date of the NBU price used for the valuation,
 *                         or {@code null} when no price is available
 */
public record MetalHoldingsDto(
        MetalType metalType,
        String valCode,
        BigDecimal totalWeightGrams,
        BigDecimal pricePerGramUah,
        BigDecimal valueInUah,
        LocalDate priceDate
) {}
