package com.dnu.sfm.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import com.dnu.sfm.model.Currency;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * One editable row of the "Exchange Rates" form: the currency (fixed), the
 * market buy/sell prices the user wants to store in UAH per one unit of the
 * currency (both optional - an empty field keeps the previously saved price)
 * and the previously saved values for display beside the inputs.
 */
@Getter
@Setter
@NoArgsConstructor
public class ExchangeRateRow {

    /** The currency the row belongs to; fixed by the controller, rendered read-only. */
    private Currency currency;

    /**
     * Market buy price in UAH per one unit of {@code currency}; {@code null}
     * means "leave the previously saved price untouched".
     */
    @DecimalMin(value = "0.000001", message = "{v.rate.price.positive}")
    @Digits(integer = 12, fraction = 6, message = "{v.rate.price.precision}")
    private BigDecimal buyPrice;

    /**
     * Market sell price in UAH per one unit of {@code currency}; {@code null}
     * means "leave the previously saved price untouched".
     */
    @DecimalMin(value = "0.000001", message = "{v.rate.price.positive}")
    @Digits(integer = 12, fraction = 6, message = "{v.rate.price.precision}")
    private BigDecimal sellPrice;

    /** Previously saved buy price for display beside the input (not bound). */
    private BigDecimal savedBuyPrice;

    /** Previously saved sell price for display beside the input (not bound). */
    private BigDecimal savedSellPrice;

    /** Previously saved rate date for display beside the inputs (not bound). */
    private LocalDate savedRateDate;

    public ExchangeRateRow(Currency currency) {
        this.currency = currency;
    }
}
