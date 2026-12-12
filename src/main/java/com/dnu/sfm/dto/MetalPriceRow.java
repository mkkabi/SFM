package com.dnu.sfm.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import com.dnu.sfm.model.Currency;
import com.dnu.sfm.model.MetalType;

import java.math.BigDecimal;

/**
 * One editable row of the "Set Metal Prices" form: the metal (fixed),
 * the price per gram the user wants to store (optional - an empty field keeps
 * the previously saved price) and the currency the price is denominated in.
 */
@Getter
@Setter
@NoArgsConstructor
public class MetalPriceRow {

    /** The metal the row belongs to; fixed by the controller, rendered read-only. */
    private MetalType metalType;

    /**
     * Price per gram in {@code currency}; {@code null} means "leave the
     * previously saved price untouched".
     */
    @DecimalMin(value = "0.0001", message = "{v.metal.price.positive}")
    @Digits(integer = 15, fraction = 4, message = "{v.metal.price.precision}")
    private BigDecimal pricePerGram;

    /** Currency the price is entered in (USD, EUR or UAH). */
    @NotNull(message = "{v.currency.required}")
    private Currency currency;

    /** Previously saved price per gram for display beside the input (not bound). */
    private BigDecimal savedPricePerGram;

    /** Previously saved currency for the pre-selection of the dropdown (not bound). */
    private Currency savedCurrency;

    /** Previously saved date of entry for display beside the input (not bound). */
    private java.time.LocalDate savedEntryDate;

    public MetalPriceRow(MetalType metalType, Currency defaultCurrency) {
        this.metalType = metalType;
        this.currency = defaultCurrency;
    }
}
