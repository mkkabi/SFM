package com.dnu.sfm.dto;

import com.dnu.sfm.model.AccountStatus;
import com.dnu.sfm.model.Currency;
import com.dnu.sfm.model.MetalType;
import com.dnu.sfm.model.PreciousMetalAccount;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PastOrPresent;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Data Transfer Object / form-backing object for creating a precious metal
 * account (gold or silver).
 * <p>
 * Implemented as an immutable record with compact validation and an explicit
 * no-args constructor for Spring/Thymeleaf form binding, mirroring
 * {@link AccountDto}.
 */
public record PreciousMetalAccountDto(
        Long id,

        @NotBlank(message = "{v.account.name.required}")
        @Size(min = 2, max = 100, message = "{v.account.name.size}")
        String name,

        @NotNull(message = "{v.metal.type.required}")
        MetalType metalType,

        @NotNull(message = "{v.currency.required}")
        Currency currency,

        @NotNull(message = "{v.status.required}")
        AccountStatus status,

        @NotNull
        @PastOrPresent(message = "{v.date.pastOrPresent}")
        LocalDate startDate,

        @NotNull(message = "{v.metal.weight.required}")
        @DecimalMin(value = "0.000", message = "{v.metal.weight.negative}")
        @Digits(integer = 11, fraction = 3, message = "{v.metal.weight.precision}")
        BigDecimal totalWeightGrams,

        /**
         * Optional purchase price per gram for the opening stock; required by
         * the service when {@code totalWeightGrams} is greater than zero.
         */
        @DecimalMin(value = "0.0001", message = "{v.metal.price.negative}")
        @Digits(integer = 15, fraction = 4, message = "{v.metal.price.precision}")
        BigDecimal pricePerGram
) {

        /**
         * Compact constructor: normalizes null defaults and enforces domain invariants.
         */
        public PreciousMetalAccountDto {
                currency = currency != null ? currency : Currency.USD;
                status = status != null ? status : AccountStatus.ACTIVE;
                startDate = startDate != null ? startDate : LocalDate.now();
                totalWeightGrams = totalWeightGrams != null ? totalWeightGrams : BigDecimal.ZERO;
        }

        /**
         * Empty constructor for form-backing initialization (e.g., new PreciousMetalAccountDto()).
         */
        public PreciousMetalAccountDto() {
                this(null, "", MetalType.GOLD, Currency.USD, AccountStatus.ACTIVE, LocalDate.now(),
                        BigDecimal.ZERO, null);
        }

        /**
         * Maps a PreciousMetalAccount entity to a PreciousMetalAccountDto instance.
         */
        public static PreciousMetalAccountDto fromEntity(PreciousMetalAccount account) {
                if (account == null) {
                        return null;
                }
                return new PreciousMetalAccountDto(
                        account.getId(),
                        account.getName(),
                        account.getMetalType(),
                        account.getCurrency(),
                        account.getStatus(),
                        account.getStartDate(),
                        account.getTotalWeightGrams(),
                        null
                );
        }
}
