package com.dnu.sfm.service.impl;

import com.dnu.sfm.dto.FinancialGoalFormDto;
import com.dnu.sfm.dto.GoalAllocationRowDto;
import com.dnu.sfm.exception.GoalNotFoundException;
import com.dnu.sfm.model.Account;
import com.dnu.sfm.model.DepositAccount;
import com.dnu.sfm.model.FinancialGoal;
import com.dnu.sfm.model.GoalAccountAllocation;
import com.dnu.sfm.model.GoalStatus;
import com.dnu.sfm.repository.FinancialGoalRepository;
import com.dnu.sfm.repository.GoalAccountAllocationRepository;
import com.dnu.sfm.service.AccountService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Transactional write side of the financial-goal feature: creates, updates
 * and deletes goals together with their {@link GoalAccountAllocation} rows,
 * enforcing the overbooking invariant (an account's combined shares across
 * all goals never exceed 100.0000%) and every form contract before anything
 * is persisted. It also owns the <b>maturity-payout migration</b>: when a
 * {@link DepositAccount} is closed, its goal allocations are re-pointed onto
 * the cash account that received the payout (see
 * {@link #migrateClosedDepositAllocations(Long, Long)}).
 * <p>
 * This class exists as a <b>separate bean</b> from the orchestrating
 * {@link FinancialGoalServiceImpl} for the same reason the inflation chart
 * services do: the write methods need {@code @Transactional} semantics, while
 * the progress projection that follows a write reaches remote providers
 * (inflation estimate, NBU rates) and must stay <b>outside</b> any database
 * transaction. Calling the transactional methods from another bean keeps
 * both guarantees intact - no Spring self-invocation, no SQLite connection
 * held while waiting on an external API.
 * <p>
 * Ordering note: on update, every allocation is validated (account
 * existence, percentage range, overbooking) <b>before</b> the goal entity is
 * mutated, so the overbooking queries see the session's pristine state and
 * the goal's own current share is excluded via the snapshot taken at load
 * time - never via a half-flushed entity.
 */
@Slf4j
@Service
@RequiredArgsConstructor
@Transactional
public class FinancialGoalStore {

    /** The total share an account may carry across all goals. */
    private static final BigDecimal HUNDRED = new BigDecimal("100");

    /** Storage scale of the percentage columns (matches the entity). */
    private static final int PERCENT_SCALE = 4;

    /** Column length of {@code financial_goals.name}. */
    private static final int NAME_MAX_LENGTH = 100;

    /** Column length of {@code financial_goals.description}. */
    private static final int DESCRIPTION_MAX_LENGTH = 500;

    private final FinancialGoalRepository goalRepository;
    private final GoalAccountAllocationRepository allocationRepository;
    private final AccountService accountService;

    /**
     * Creates a new goal anchored to today's purchasing power, attaches the
     * requested allocations and persists everything in one atomic write (the
     * goal cascades its allocations).
     *
     * @param form the full desired state of the new goal
     * @return the persisted goal with its generated id and allocations
     * @throws IllegalArgumentException if a form field violates its contract;
     *         a new goal additionally requires a target date strictly after
     *         today (a goal with no time horizon cannot be planned for)
     * @throws com.dnu.sfm.exception.AccountNotFoundException if an allocation
     *         references an unknown account
     * @throws IllegalStateException if an allocation would overbook its
     *         account
     */
    public FinancialGoal createGoal(FinancialGoalFormDto form) {
        requireForm(form);
        LocalDate today = LocalDate.now();
        if (!form.getTargetDate().isAfter(today)) {
            throw new IllegalArgumentException(
                    "Target date must be strictly after today - a new goal needs a future deadline.");
        }

        FinancialGoal goal = new FinancialGoal(
                form.getName().trim(),
                trimmedDescription(form.getDescription()),
                form.getTargetAmountToday(),
                form.getCurrency(),
                today,
                form.getTargetDate());
        // The form states the cost in today's money, so today is the anchor
        // (t = 0) the stored amount's purchasing power is valid for.
        goal.setBaselineDate(today);
        goal.setStatus(form.getStatus() != null ? form.getStatus() : GoalStatus.ACTIVE);
        for (GoalAccountAllocation allocation : buildPlannedAllocations(goal, form.getAllocations(), Map.of())) {
            goal.addAllocation(allocation);
        }

        FinancialGoal saved = goalRepository.save(goal);
        log.info("Created {} with {} allocation(s)", saved.describe(), saved.getAllocations().size());
        return saved;
    }

    /**
     * Updates the scalar fields of an existing goal and replaces its
     * allocation list with the form's full list (accounts missing from the
     * list are detached via orphanRemoval). All allocations are validated
     * before the entity is touched, so a rejected form never leaves a
     * partially applied update.
     * <p>
     * <b>Baseline re-anchoring.</b> The form always states the target amount
     * in <b>today's</b> purchasing power, so whenever the stored value
     * changes the goal's {@code baselineDate} is refreshed to the edit date;
     * edits that keep the amount untouched leave the baseline (and therefore
     * the elapsed-inflation adjustment in the progress projection) alone.
     *
     * @param id   primary key of the goal to update
     * @param form the full desired state of the goal
     * @return the persisted, updated goal
     * @throws GoalNotFoundException if no goal exists for the id
     * @throws IllegalArgumentException if a form field violates its contract;
     *         the target date must stay strictly after the goal's immutable
     *         creation date
     * @throws com.dnu.sfm.exception.AccountNotFoundException if an allocation
     *         references an unknown account
     * @throws IllegalStateException if an allocation would overbook its
     *         account after excluding this goal's own current share
     */
    public FinancialGoal updateGoal(Long id, FinancialGoalFormDto form) {
        requireForm(form);
        FinancialGoal goal = goalRepository.findByIdWithAllocations(id)
                .orElseThrow(() -> new GoalNotFoundException(id));
        if (!form.getTargetDate().isAfter(goal.getCreatedAt())) {
            throw new IllegalArgumentException(
                    "Target date must be strictly after the goal's creation date (" + goal.getCreatedAt() + ").");
        }

        // The goal's own current shares, by account id: they are part of the
        // stored overbooking sum but are being replaced by this update, so
        // they must not count against it.
        Map<Long, BigDecimal> ownPercentByAccount = new HashMap<>();
        for (GoalAccountAllocation allocation : goal.getAllocations()) {
            ownPercentByAccount.put(allocation.getAccount().getId(), allocation.getAllocationPercent());
        }

        // Validate everything first - the queries below must run before any
        // entity mutation reaches the persistence context's flush queue.
        List<GoalAccountAllocation> planned =
                buildPlannedAllocations(goal, form.getAllocations(), ownPercentByAccount);

        boolean amountChanged = form.getTargetAmountToday().compareTo(goal.getTargetAmountToday()) != 0;

        for (GoalAccountAllocation existing : List.copyOf(goal.getAllocations())) {
            goal.removeAllocation(existing);
        }
        for (GoalAccountAllocation allocation : planned) {
            goal.addAllocation(allocation);
        }

        goal.setName(form.getName().trim());
        goal.setDescription(trimmedDescription(form.getDescription()));
        goal.setTargetAmountToday(form.getTargetAmountToday());
        if (amountChanged) {
            // The user re-stated what the goal costs today: re-anchor the
            // purchasing power to the edit date so the projection compounds
            // elapsed inflation from the new anchor, not the old one.
            goal.setBaselineDate(LocalDate.now());
        }
        goal.setCurrency(form.getCurrency());
        goal.setTargetDate(form.getTargetDate());
        if (form.getStatus() != null) {
            goal.setStatus(form.getStatus());
        }

        FinancialGoal saved = goalRepository.save(goal);
        log.info("Updated {} with {} allocation(s) (baseline re-anchored: {})",
                saved.describe(), saved.getAllocations().size(), amountChanged);
        return saved;
    }

    /**
     * Deletes a goal; its allocation rows go with it through the entity's
     * cascade, the backing accounts are untouched.
     *
     * @param id primary key of the goal to delete
     * @throws GoalNotFoundException if no goal exists for the id
     */
    public void deleteGoal(Long id) {
        if (!goalRepository.existsById(id)) {
            throw new GoalNotFoundException(id);
        }
        goalRepository.deleteById(id);
        log.info("Deleted financial goal #{}", id);
    }

    /**
     * Re-points the goal allocations of a <b>closed</b> deposit account onto
     * the cash account that received the maturity payout. By design an active
     * deposit counts only its principal toward a goal (interest is not
     * guaranteed until the maturity close settles the payout into cash), so
     * once the deposit closes and its balance drops to zero, every allocation
     * row that stays behind would silently contribute {@code 0.00} to its
     * goal. This hook moves each {@link GoalStatus#ACTIVE} goal's share onto
     * the receiving account, up to the percent that account still has free
     * (its overbooking invariant must never be violated).
     * <p>
     * Shares are migrated greedily in allocation-id order: each row moves
     * {@code min(its share, remaining free percent of the receiver)}. A row
     * that moves fully is deleted; a partially moved row keeps its leftover
     * share (contributing nothing while the deposit is closed - the goal
     * details view flags it as an inactive account). Shares of goals that are
     * not {@link GoalStatus#ACTIVE} (achieved, paused, archived) stay put,
     * and an existing (goal, receiver) allocation pair is merged in place.
     * The method runs inside the caller's transaction (the deposit close),
     * so both legs close atomically.
     *
     * @param closedDepositAccountId id of the deposit account that was just
     *                               closed (balance zero, status CLOSED)
     * @param receivingAccountId     id of the cash account that received the
     *                               payout
     * @return the total percentage share that was actually migrated
     *         (0.0000 when the deposit backs no active goal or the receiver
     *         has no free allocation percent left)
     * @throws com.dnu.sfm.exception.AccountNotFoundException if the receiving
     *         account no longer exists
     */
    public BigDecimal migrateClosedDepositAllocations(Long closedDepositAccountId, Long receivingAccountId) {
        Account receiving = accountService.getAccountById(receivingAccountId);
        List<GoalAccountAllocation> rows = allocationRepository.findByAccountId(closedDepositAccountId);
        if (rows.isEmpty()) {
            return BigDecimal.ZERO.setScale(PERCENT_SCALE, RoundingMode.HALF_UP);
        }

        // Free allocation percent of the receiver (never negative): the same
        // overbooking budget the goal form edits are validated against.
        BigDecimal remaining = HUNDRED
                .subtract(allocationRepository.sumAllocationPercentByAccountId(receivingAccountId))
                .max(BigDecimal.ZERO);
        BigDecimal migrated = BigDecimal.ZERO;

        for (GoalAccountAllocation row : rows.stream()
                .sorted(Comparator.comparing(GoalAccountAllocation::getId,
                        Comparator.nullsLast(Comparator.naturalOrder())))
                .toList()) {
            FinancialGoal goal = row.getGoal();
            if (goal == null || goal.getStatus() != GoalStatus.ACTIVE) {
                continue;
            }
            BigDecimal share = row.getAllocationPercent();
            if (share == null || share.signum() <= 0 || remaining.signum() <= 0) {
                continue;
            }
            BigDecimal move = share.min(remaining).setScale(PERCENT_SCALE, RoundingMode.HALF_UP);
            if (move.signum() <= 0) {
                continue;
            }

            GoalAccountAllocation merged = allocationRepository
                    .findByGoalIdAndAccountId(goal.getId(), receivingAccountId)
                    .orElse(null);
            if (merged != null) {
                merged.setAllocationPercent(merged.getAllocationPercent().add(move)
                        .setScale(PERCENT_SCALE, RoundingMode.HALF_UP));
                allocationRepository.save(merged);
            } else {
                allocationRepository.save(new GoalAccountAllocation(goal, receiving, move, LocalDate.now()));
            }

            BigDecimal leftover = share.subtract(move);
            if (leftover.signum() > 0) {
                row.setAllocationPercent(leftover.setScale(PERCENT_SCALE, RoundingMode.HALF_UP));
                allocationRepository.save(row);
            } else {
                allocationRepository.delete(row);
            }

            remaining = remaining.subtract(move);
            migrated = migrated.add(move);
            log.info("Migrated {}% of goal #{} from closed deposit account #{} to receiving account #{}",
                    move, goal.getId(), closedDepositAccountId, receivingAccountId);
        }

        return migrated.setScale(PERCENT_SCALE, RoundingMode.HALF_UP);
    }

    /**
     * Validates and resolves every allocation input into a
     * {@link GoalAccountAllocation} (assignment date = today) without
     * touching any entity - the caller applies the returned list afterwards.
     *
     * @param goal                 the goal the allocations belong to (used
     *                             only as the allocation's back reference)
     * @param inputs               the full desired allocation list; null or
     *                             empty yields an empty plan (an unbacked
     *                             goal)
     * @param ownPercentByAccount  shares of the goal being replaced, by
     *                             account id - excluded from the overbooking
     *                             check; empty for a new goal
     * @throws IllegalArgumentException for null/duplicate account ids or
     *         percentages outside (0, 100]
     * @throws com.dnu.sfm.exception.AccountNotFoundException for unknown
     *         accounts
     * @throws IllegalStateException when the requested share would overbook
     *         the account
     */
    private List<GoalAccountAllocation> buildPlannedAllocations(FinancialGoal goal,
            List<GoalAllocationRowDto> inputs,
            Map<Long, BigDecimal> ownPercentByAccount) {
        List<GoalAccountAllocation> planned = new ArrayList<>();
        if (inputs == null || inputs.isEmpty()) {
            return planned;
        }

        Set<Long> seenAccounts = new HashSet<>();
        for (GoalAllocationRowDto input : inputs) {
            if (input == null || input.getAccountId() == null) {
                throw new IllegalArgumentException("Each allocation needs an account id.");
            }
            if (!seenAccounts.add(input.getAccountId())) {
                throw new IllegalArgumentException(
                        "Account #" + input.getAccountId() + " is listed more than once - merge its shares into a single allocation.");
            }
            Account account = accountService.getAccountById(input.getAccountId());
            BigDecimal percent = requireValidPercent(input.getAllocationPercent(), account);

            // Overbooking check: everything other goals hold on this account,
            // plus the requested share, must stay within 100.0000%. The goal's
            // own (about-to-be-replaced) share is excluded via the snapshot.
            BigDecimal allocatedElsewhere = allocationRepository
                    .sumAllocationPercentByAccountId(account.getId())
                    .subtract(ownPercentByAccount.getOrDefault(account.getId(), BigDecimal.ZERO))
                    .max(BigDecimal.ZERO);
            BigDecimal totalAfterChange = allocatedElsewhere.add(percent);
            if (totalAfterChange.compareTo(HUNDRED) > 0) {
                throw new IllegalStateException(
                        "Account '" + account.getName() + "' cannot be allocated " + percent
                                + "%: " + allocatedElsewhere
                                + "% are already assigned to other goals, which would overbook the account to "
                                + totalAfterChange + "% (100% max).");
            }
            planned.add(new GoalAccountAllocation(goal, account, percent, LocalDate.now()));
        }
        return planned;
    }

    /**
     * Checks the percentage contract (strictly positive, at most 100) and
     * normalizes it to the stored scale of 4 decimals.
     */
    private static BigDecimal requireValidPercent(BigDecimal percent, Account account) {
        if (percent == null || percent.signum() <= 0) {
            throw new IllegalArgumentException(
                    "Allocation percentage for account '" + account.getName() + "' must be strictly positive.");
        }
//        if (percent.compareTo(HUNDRED) > 0) {
//            throw new IllegalArgumentException(
//                    "Allocation percentage for account '" + account.getName() + "' cannot exceed 100.");
//        }
        if (percent.stripTrailingZeros().scale() > 0) {
            throw new IllegalArgumentException(
                    "Allocation percentage for account '" + account.getName() + "' must be a whole number.");
        }
        return percent.setScale(PERCENT_SCALE, RoundingMode.HALF_UP);
    }

    /**
     * Validates the fields every create/update share (entity constructors
     * re-check the invariants, but these messages name the form field).
     */
    private static void requireForm(FinancialGoalFormDto form) {
        if (form == null) {
            throw new IllegalArgumentException("Goal form must not be null.");
        }
        if (form.getName() == null || form.getName().isBlank()) {
            throw new IllegalArgumentException("Goal name must not be blank.");
        }
        if (form.getName().trim().length() > NAME_MAX_LENGTH) {
            throw new IllegalArgumentException("Goal name must not exceed " + NAME_MAX_LENGTH + " characters.");
        }
        if (form.getDescription() != null && form.getDescription().trim().length() > DESCRIPTION_MAX_LENGTH) {
            throw new IllegalArgumentException(
                    "Goal description must not exceed " + DESCRIPTION_MAX_LENGTH + " characters.");
        }
        if (form.getTargetAmountToday() == null || form.getTargetAmountToday().signum() <= 0) {
            throw new IllegalArgumentException("Target amount must be strictly positive.");
        }
        if (form.getCurrency() == null) {
            throw new IllegalArgumentException("Goal currency must not be null.");
        }
        if (form.getTargetDate() == null) {
            throw new IllegalArgumentException("Target date must not be null.");
        }
    }

    /** Trims the description; blank text is stored as {@code null}. */
    private static String trimmedDescription(String description) {
        if (description == null || description.isBlank()) {
            return null;
        }
        return description.trim();
    }
}
