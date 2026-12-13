package com.dnu.sfm.dto;

import com.dnu.sfm.model.Currency;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;

/**
 * One editable (account, share) row of the {@link FinancialGoalFormDto}
 * form-backing bean, bound from Thymeleaf through the indexed property
 * syntax {@code allocations[i].accountId} / {@code allocations[i].allocationPercent}
 * (same convention as {@code MetalPricesForm}).
 * <p>
 * The bean carries three <b>display helpers</b> that the controller fills in
 * for rendering and that Spring MVC never binds from the request (only
 * {@code accountId} and {@code allocationPercent} arrive as form fields):
 * {@code accountName} and {@code accountCurrency} identify the account next
 * to its input, and {@code maxAvailablePercent} shows how much of the
 * account is still free for goal allocations
 * ({@code 100 - sum of the shares of all other goals}).
 * <p>
 * {@code allocationPercent} is nullable: an account the user does not want to
 * back the goal with simply stays empty, and the controller drops rows
 * without a positive percentage before calling the service layer. A submitted
 * percentage must be a number within {@code [0.01, 100.00]} with at most
 * 3 integer and 4 fractional digits (the stored scale of the allocation
 * columns); the messages resolve through the {@code v.goal.alloc.*} bundle
 * entries via the {@code MessageSource}.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class GoalAllocationRowDto {

    /**
     * Primary key of the backing {@link com.dnu.sfm.model.Account}; unknown
     * ids fail with
     * {@link com.dnu.sfm.exception.AccountNotFoundException} in the service
     * layer.
     */
    private Long accountId;

    /** Display helper: user-facing name of the account, filled by the controller. */
    private String accountName;

    /** Display helper: currency the account itself is denominated in. */
    private Currency accountCurrency;

    /**
     * Display helper: still-allocatable percentage of the account's value
     * (scale 4), after subtracting the shares of all other goals; filled by
     * the controller via
     * {@code FinancialGoalService#getRemainingAllocatablePercent}.
     */
    private BigDecimal maxAvailablePercent;

    /**
     * Share of the account's current value counted toward the goal, as a
     * percentage (100 = the whole account). {@code null} when the account is
     * not backing the goal.
     */
    @DecimalMin(value = "0.01", message = "{v.goal.alloc.min}")
    @DecimalMax(value = "100.00", message = "{v.goal.alloc.max}")
    @Digits(integer = 3, fraction = 4, message = "{v.goal.alloc.precision}")
    private BigDecimal allocationPercent;
}
