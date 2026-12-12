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
 * Form-backing object of the "Settings &rarr; Exchange Rates" page: one rate
 * date shared by the submission plus an editable buy/sell row per available
 * currency (the base currency UAH excluded). Rows are pre-built by the
 * controller in enum order, so the indexed request parameters
 * ({@code rows[0].buyPrice}, ...) bind back onto the same currency.
 */
@Getter
@Setter
@NoArgsConstructor
public class ExchangeRatesForm {

    /**
     * Rate date typed by the user for the submitted quotes (backdated entries
     * are allowed). Rates already stored for this date are updated in place.
     */
    @NotNull(message = "{v.rate.date.required}")
    @PastOrPresent(message = "{v.rate.date.pastOrPresent}")
    private LocalDate rateDate = LocalDate.now();

    /** One row per available currency, base UAH excluded; {@code @Valid} cascades into every row. */
    @Valid
    private List<ExchangeRateRow> rows = new ArrayList<>();

    public ExchangeRatesForm(List<ExchangeRateRow> rows) {
        this.rows = rows;
    }
}
