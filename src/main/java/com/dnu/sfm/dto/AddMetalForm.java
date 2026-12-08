package com.dnu.sfm.dto;

import com.dnu.sfm.model.MetalTransactionType;
import com.dnu.sfm.model.MetalType;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PastOrPresent;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Form-backing object for the "Add Metal" page: registers one metal movement
 * (add or withdraw) against the user's precious metal accounts.
 * <p>
 * {@code accountId} may be left empty - the service then chooses the account
 * automatically when the user owns exactly one account of the selected metal.
 */
public record AddMetalForm(

        @NotNull(message = "{v.metal.type.required}")
        MetalType metalType,

        /** Target account; null means "choose automatically". */
        Long accountId,

        @NotNull(message = "{v.metal.operation.required}")
        MetalTransactionType operation,

        @NotNull(message = "{v.metal.weight.required}")
        @DecimalMin(value = "0.001", message = "{v.metal.weight.positive}")
        @Digits(integer = 11, fraction = 3, message = "{v.metal.weight.precision}")
        BigDecimal weightGrams,

        @NotNull(message = "{v.metal.price.required}")
        @DecimalMin(value = "0.0001", message = "{v.metal.price.positive}")
        @Digits(integer = 15, fraction = 4, message = "{v.metal.price.precision}")
        BigDecimal pricePerGram,

        @NotNull(message = "{v.metal.date.required}")
        @PastOrPresent(message = "{v.metal.date.pastOrPresent}")
        LocalDate date
) {

        /**
         * Empty constructor for form-backing initialization with sensible defaults.
         */
        public AddMetalForm {
                weightGrams = weightGrams != null ? weightGrams : BigDecimal.ZERO;
                pricePerGram = pricePerGram != null ? pricePerGram : BigDecimal.ZERO;
                date = date != null ? date : LocalDate.now();
        }

        public AddMetalForm() {
                this(null, null, MetalTransactionType.ADD, BigDecimal.ZERO, BigDecimal.ZERO, LocalDate.now());
        }
}
