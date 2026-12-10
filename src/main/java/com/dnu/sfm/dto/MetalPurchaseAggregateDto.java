package com.dnu.sfm.dto;

import com.dnu.sfm.model.Currency;
import com.dnu.sfm.model.MetalType;

import java.math.BigDecimal;

/**
 * Aggregated ADD movements of one metal type in one account currency, as
 * produced by the purchase aggregate query of
 * {@code MetalTransactionRepository}: the total purchased weight (grams are
 * currency-independent) and the total recorded purchase value in that
 * currency.
 * <p>
 * Withdrawals are deliberately excluded from the aggregation so that the
 * prices recorded at withdrawal time can never distort the average purchase
 * cost (average cost method) computed from these rows.
 *
 * @param metalType         metal the aggregate belongs to (GOLD or SILVER)
 * @param currency          account currency the purchase values are recorded in
 * @param totalWeightGrams  sum of {@code weightGrams} over all ADD movements of
 *                          the metal in accounts of this currency, in grams
 * @param totalValue        sum of {@code totalValue} over the same movements,
 *                          in {@code currency}
 */
public record MetalPurchaseAggregateDto(
        MetalType metalType,
        Currency currency,
        BigDecimal totalWeightGrams,
        BigDecimal totalValue
) {}
