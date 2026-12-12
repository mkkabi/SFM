package com.dnu.sfm.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PastOrPresent;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * Form-backing object of the "Settings &rarr; Set Metal Prices" page: one
 * date of entry shared by the submission plus an editable price/currency row
 * per {@link com.dnu.sfm.model.MetalType}. Rows are pre-built by the
 * controller in enum order, so the indexed request parameters
 * ({@code rows[0].pricePerGram}, ...) bind back onto the same metal.
 */
@Getter
@Setter
@NoArgsConstructor
public class MetalPricesForm {

    /**
     * Date of entry typed by the user for the submitted prices (backdated
     * entries are allowed).
     */
    @NotNull(message = "{v.metal.date.required}")
    @PastOrPresent(message = "{v.metal.date.pastOrPresent}")
    private LocalDate entryDate = LocalDate.now();

    /** One row per metal, gold first; {@code @Valid} cascades into every row. */
    @Valid
    private List<MetalPriceRow> rows = new ArrayList<>();

    public MetalPricesForm(List<MetalPriceRow> rows) {
        this.rows = rows;
    }
}
