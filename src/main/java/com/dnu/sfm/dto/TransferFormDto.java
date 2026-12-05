package com.dnu.sfm.dto;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;

/**
 * Form-backing object for the "Transfer Funds" page.
 * <p>
 * A user can transfer funds between cash accounts and from a cash account
 * to a deposit account. Each transfer registers a transaction in both
 * accounts: a DEBIT on the source and a CREDIT on the target.
 */
public record TransferFormDto(
        @NotNull(message = "{v.transfer.from.required}")
        Long fromAccountId,

        @NotNull(message = "{v.transfer.to.required}")
        Long toAccountId,

        @NotNull(message = "{v.transfer.amount.required}")
        @DecimalMin(value = "0.01", message = "{v.transfer.amount.min}")
        @Digits(integer = 15, fraction = 2, message = "{v.amount.precision}")
        BigDecimal amount
) {

    /**
     * Empty constructor for form-backing initialization (e.g., new TransferFormDto()).
     */
    public TransferFormDto() {
        this(null, null, null);
    }

    /**
     * Cross-field validation: source and target must be different accounts.
     */
    @AssertTrue(message = "{v.transfer.different}")
    public boolean isAccountsValid() {
        return fromAccountId == null || toAccountId == null || !fromAccountId.equals(toAccountId);
    }
}
