package com.dnu.sfm.dto;

import com.dnu.sfm.model.Currency;
import com.dnu.sfm.model.FinancialGoal;
import com.dnu.sfm.model.GoalStatus;
import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Future;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Inbound form payload for creating and updating a {@link FinancialGoal},
 * bound from the Thymeleaf form through {@code th:object="${goal}"}. A mutable
 * JavaBean (not a record) so Spring MVC can bind, re-render and re-populate
 * it across the create/edit round-trips.
 * <p>
 * The target amount is expressed in <b>today's purchasing power</b> (real
 * terms) exactly like {@link FinancialGoal#getTargetAmountToday()}; the
 * service layer projects it onto the target date by applying inflation.
 * Every constraint message references a {@code v.goal.*} bundle key resolved
 * through the {@code MessageSource}, so the errors render localized in both
 * English and Ukrainian.
 * <p>
 * {@code allocations} carries the <b>full desired allocation list</b> as one
 * editable {@link GoalAllocationRowDto} row per existing account: on update,
 * an account missing from the list is detached from the goal (orphanRemoval)
 * and listed accounts are written as an upsert of the (goal, account) row.
 * The controller drops rows without a positive percentage before calling the
 * service layer, and the service layer validates that every account's
 * combined shares across all goals stay at or below 100.0000% before
 * persisting anything.
 */
@Getter
@Setter
@NoArgsConstructor
public class FinancialGoalFormDto {

    /**
     * Primary key of the goal; {@code null} while the form creates a new
     * goal, populated on the edit screen.
     */
    private Long id;

    /** Short user-facing goal name (mandatory, non-blank, 2-100 characters). */
    @NotBlank(message = "{v.goal.name.required}")
    @Size(min = 2, max = 100, message = "{v.goal.name.size}")
    private String name;

    /** Optional free-text description (max 500 characters). */
    @Size(max = 500, message = "{v.goal.description.size}")
    private String description;

    /** Target cost in today's purchasing power, strictly positive (e.g. 1000000.00). */
    @NotNull(message = "{v.goal.targetAmount.required}")
    @DecimalMin(value = "0.01", message = "{v.goal.targetAmount.positive}")
    @Digits(integer = 15, fraction = 2, message = "{v.goal.targetAmount.precision}")
    private BigDecimal targetAmountToday;

    /** Purchasing-power currency (UAH, USD or EUR); all progress figures use it. */
    @NotNull(message = "{v.goal.currency.required}")
    private Currency currency;

    /**
     * Deadline, strictly in the future at binding time. The service layer
     * additionally requires the date to stay after the goal's creation date
     * on update, since the purchasing-power anchor never moves.
     */
    @NotNull(message = "{v.goal.targetDate.required}")
    @Future(message = "{v.goal.targetDate.future}")
    private LocalDate targetDate;

    /** Desired lifecycle state; defaults to {@link GoalStatus#ACTIVE}. */
    @NotNull(message = "{v.goal.status.required}")
    private GoalStatus status = GoalStatus.ACTIVE;

    /**
     * The full list of backing account shares as editable rows - one per
     * existing account, prepared by the controller; never {@code null}.
     */
    @Valid
    private List<GoalAllocationRowDto> allocations = new ArrayList<>();

    /**
     * Cross-field rule checked by Bean Validation: the same account must not
     * be listed twice with a submitted (non-null, positive) share - duplicate
     * rows would silently overwrite each other. The {@code is}-getter shape
     * maps the constraint to the {@code uniqueAllocatedAccounts} property, so
     * the view layer can resolve and render the
     * {@code v.goal.alloc.duplicate} message inside the form's error alert.
     *
     * @return {@code true} when every allocated account id is unique
     */
    @AssertTrue(message = "{v.goal.alloc.duplicate}")
    public boolean isUniqueAllocatedAccounts() {
        if (allocations == null) {
            return true;
        }
        Set<Long> seen = new HashSet<>();
        for (GoalAllocationRowDto row : allocations) {
            if (row == null
                    || row.getAccountId() == null
                    || row.getAllocationPercent() == null
                    || row.getAllocationPercent().signum() <= 0) {
                continue;
            }
            if (!seen.add(row.getAccountId())) {
                return false;
            }
        }
        return true;
    }
}
