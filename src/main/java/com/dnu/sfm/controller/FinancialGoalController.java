package com.dnu.sfm.controller;

import com.dnu.sfm.dto.FinancialGoalFormDto;
import com.dnu.sfm.dto.GoalAllocationDetailDto;
import com.dnu.sfm.dto.GoalAllocationRowDto;
import com.dnu.sfm.dto.GoalProgressDto;
import com.dnu.sfm.dto.InflationEstimateDto;
import com.dnu.sfm.exception.AccountNotFoundException;
import com.dnu.sfm.exception.GoalNotFoundException;
import com.dnu.sfm.i18n.UserMessages;
import com.dnu.sfm.model.Account;
import com.dnu.sfm.model.Currency;
import com.dnu.sfm.model.GoalStatus;
import com.dnu.sfm.service.AccountService;
import com.dnu.sfm.service.FinancialGoalService;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Web and REST layer of the financial-goal feature. The MVC endpoints follow
 * the project's controller conventions: localized flash messages through
 * {@link UserMessages}, {@code @Valid} form binding of the
 * {@link FinancialGoalFormDto} JavaBean (re-rendering {@code goal-form}
 * with the submitted values when validation or the service layer rejects it)
 * and redirects with success/error flash attributes. The read-only REST
 * endpoint exposes the full {@link GoalProgressDto} projection as JSON for
 * the Chart.js visualization on the goal details page and for dynamic UI
 * updates (same pattern as {@code HomeController}'s API endpoints).
 */
@Slf4j
@Controller
@RequestMapping("/goals")
@RequiredArgsConstructor
public class FinancialGoalController {

    private final FinancialGoalService financialGoalService;
    private final AccountService accountService;
    private final UserMessages messages;
    private final ObjectMapper objectMapper;

    // ------------------------------------------------------------------
    // Goals overview dashboard
    // ------------------------------------------------------------------

    /**
     * The goals dashboard: one progress card per goal with the real-money
     * summary and the inflation scenario projections.
     */
    @GetMapping
    public String listGoals(Model model) {
        model.addAttribute("goals", financialGoalService.getAllGoalProgress());
        return "goals";
    }

    // ------------------------------------------------------------------
    // Create goal
    // ------------------------------------------------------------------

    /**
     * Empty create form: the target date defaults to +20 years, the currency
     * to UAH and one allocation row is prepared for every existing account
     * with its remaining (unallocated) share.
     */
    @GetMapping("/new")
    public String showCreateForm(Model model) {
        FinancialGoalFormDto form = new FinancialGoalFormDto();
        form.setTargetDate(LocalDate.now().plusYears(20));
        form.setCurrency(Currency.UAH);
        form.setStatus(GoalStatus.ACTIVE);
        prepareFormModel(model, form, null, Map.of());
        return "goal-form";
    }

    /**
     * Creates the goal from the validated form. Rows without a positive
     * percentage are dropped (an account the user left empty simply does not
     * back the goal). Service-layer contract violations
     * ({@code IllegalArgumentException} for invalid fields, {@code
     * IllegalStateException} for an overbooked account,
     * {@code AccountNotFoundException} for unknown accounts) surface as
     * global errors on the re-rendered form; a success redirects to the
     * dashboard with a localized flash message.
     */
    @PostMapping("/new")
    public String createGoal(@Valid @ModelAttribute("goal") FinancialGoalFormDto form,
                             BindingResult bindingResult,
                             Model model,
                             RedirectAttributes redirectAttributes) {
        if (bindingResult.hasErrors()) {
            prepareFormModel(model, form, null, Map.of());
            return "goal-form";
        }

        List<GoalAllocationRowDto> submitted = submittedAllocations(form);
        form.setAllocations(positiveRows(submitted));
        try {
            GoalProgressDto created = financialGoalService.createGoal(form);
            redirectAttributes.addFlashAttribute("successMessage",
                    messages.get("msg.goal.created", created.name()));
            return "redirect:/goals";
        } catch (AccountNotFoundException | IllegalArgumentException | IllegalStateException ex) {
            log.warn("Goal creation rejected: {}", ex.getMessage());
            bindingResult.reject(null, messages.translate(ex.getMessage()));
            prepareFormModel(model, form, null, percentsOf(submitted));
            return "goal-form";
        }
    }

    // ------------------------------------------------------------------
    // Goal details + projection API
    // ------------------------------------------------------------------

    /**
     * Projection &amp; purchasing-power details of one goal: KPI cards, the
     * three inflation scenarios, the Chart.js trajectory visualization and
     * the per-account allocation breakdown. The pre-serialized
     * {@code goalJson} feeds the chart on first render; the REST endpoint
     * below serves the same payload for dynamic refreshes.
     */
    @GetMapping("/{id}")
    public String goalDetails(@PathVariable Long id, Model model) {
        GoalProgressDto goal = financialGoalService.getGoalProgress(id);
        model.addAttribute("goal", goal);
        try {
            model.addAttribute("goalJson", objectMapper.writeValueAsString(goal));
        } catch (JsonProcessingException ex) {
            // The chart script falls back to fetching /goals/api/{id}/projection
            log.error("Failed to serialize goal projection payload for chart", ex);
            model.addAttribute("goalJson", "null");
        }
        model.addAttribute("estimateNote", estimateNote(goal));
        return "goal-details";
    }

    /**
     * Provenance note of the bootstrap inflation estimate, rendered with the
     * same wording as the home page savings block
     * ({@code home.fv.note.intro} + {@code home.fv.note.series} with
     * pre-computed arguments - far easier to keep correct than nesting
     * message and number expressions inside the template).
     *
     * @return the localized note, or {@code null} when the currency has no
     *         usable estimate (the note is hidden)
     */
    private String estimateNote(GoalProgressDto goal) {
        InflationEstimateDto estimate = goal.inflationEstimate();
        if (!goal.inflationAvailable() || estimate == null) {
            return null;
        }
        String basisKey = "home.fv.basis." + goal.currency().name().toLowerCase(Locale.ROOT);
        return messages.get("home.fv.note.intro",
                messages.get(basisKey),
                formatPercent(estimate.sampleMeanPercent()),
                Math.round(estimate.confidenceLevel() * 100.0),
                formatPercent(estimate.lowerBoundPercent()),
                formatPercent(estimate.upperBoundPercent()),
                estimate.sampleSize(),
                String.format(Locale.ROOT, "%,d", estimate.iterations()))
                + " " + messages.get("home.fv.note.series", estimate.dataSource());
    }

    /** Formats an annual rate like the home page does: fixed 2 decimals plus the percent sign. */
    private static String formatPercent(double ratePercent) {
        return String.format(Locale.ROOT, "%.2f%%", ratePercent);
    }

    /**
     * REST projection endpoint (Chart.js / dynamic UI updates): the full
     * {@link GoalProgressDto} - metadata, real-money summary, per-account
     * valuation, 3 inflation scenarios and the multi-year trajectory - as
     * JSON. Responds {@code 404 Not Found} for an unknown goal id.
     */
    @GetMapping("/api/{id}/projection")
    @ResponseBody
    public ResponseEntity<GoalProgressDto> goalProjection(@PathVariable Long id) {
        try {
            return ResponseEntity.ok(financialGoalService.getGoalProgress(id));
        } catch (GoalNotFoundException ex) {
            return ResponseEntity.notFound().build();
        }
    }

    // ------------------------------------------------------------------
    // Edit goal
    // ------------------------------------------------------------------

    /**
     * Edit form pre-populated from the goal's current state: every existing
     * account gets a row, allocated accounts carry their stored percentage
     * and the available share excludes this goal's own allocation
     * ({@code excludeGoalId}), so re-submitting an unchanged form never
     * overbooks.
     */
    @GetMapping("/{id}/edit")
    public String showEditForm(@PathVariable Long id, Model model) {
        GoalProgressDto goal = financialGoalService.getGoalProgress(id);

        FinancialGoalFormDto form = new FinancialGoalFormDto();
        form.setId(goal.id());
        form.setName(goal.name());
        form.setDescription(goal.description());
        form.setTargetAmountToday(goal.targetAmountToday());
        form.setCurrency(goal.currency());
        form.setTargetDate(goal.targetDate());
        form.setStatus(goal.status());

        Map<Long, BigDecimal> existingPercents = new LinkedHashMap<>();
        for (GoalAllocationDetailDto row : goal.allocations()) {
            if (row.accountId() != null) {
                existingPercents.put(row.accountId(), row.allocationPercent());
            }
        }
        prepareFormModel(model, form, id, existingPercents);
        return "goal-form";
    }

    /**
     * Applies the validated edit; the form's full allocation list replaces
     * the stored one (accounts missing from the list are detached).
     * Redirects back to the goal details with a success flash message.
     */
    @PostMapping("/{id}/edit")
    public String updateGoal(@PathVariable Long id,
                             @Valid @ModelAttribute("goal") FinancialGoalFormDto form,
                             BindingResult bindingResult,
                             Model model,
                             RedirectAttributes redirectAttributes) {
        if (bindingResult.hasErrors()) {
            prepareFormModel(model, form, id, Map.of());
            return "goal-form";
        }

        List<GoalAllocationRowDto> submitted = submittedAllocations(form);
        form.setAllocations(positiveRows(submitted));
        try {
            GoalProgressDto updated = financialGoalService.updateGoal(id, form);
            redirectAttributes.addFlashAttribute("successMessage",
                    messages.get("msg.goal.updated", updated.name()));
            return "redirect:/goals/{id}";
        } catch (AccountNotFoundException | IllegalArgumentException | IllegalStateException ex) {
            log.warn("Goal update rejected: {}", ex.getMessage());
            bindingResult.reject(null, messages.translate(ex.getMessage()));
            prepareFormModel(model, form, id, percentsOf(submitted));
            return "goal-form";
        }
    }

    // ------------------------------------------------------------------
    // Delete goal
    // ------------------------------------------------------------------

    /**
     * Deletes the goal (its allocation rows cascade; the backing accounts
     * are untouched) and returns to the dashboard with a success flash
     * message. The UI confirms the action with a modal before submitting.
     */
    @PostMapping("/{id}/delete")
    public String deleteGoal(@PathVariable Long id, RedirectAttributes redirectAttributes) {
        GoalProgressDto deleted = financialGoalService.getGoalProgress(id);
        financialGoalService.deleteGoal(id);
        redirectAttributes.addFlashAttribute("successMessage", messages.get("msg.goal.deleted", deleted.name()));
        return "redirect:/goals";
    }

    // ------------------------------------------------------------------
    // Unknown goals (details / edit / delete of a stale or wrong id)
    // ------------------------------------------------------------------

    /**
     * Localized flash message + redirect to the dashboard for any goal id
     * that does not exist (matching the exception handling of
     * {@code TransactionController} / {@code DepositAccountController}).
     * The REST endpoint handles the same exception inline as a 404 response.
     */
    @ExceptionHandler(GoalNotFoundException.class)
    public String handleGoalNotFound(GoalNotFoundException ex, RedirectAttributes redirectAttributes) {
        redirectAttributes.addFlashAttribute("errorMessage", messages.translate(ex.getMessage()));
        return "redirect:/goals";
    }

    // ------------------------------------------------------------------
    // Form model preparation
    // ------------------------------------------------------------------

    /**
     * Fills the form with one editable allocation row per existing account
     * and puts every dropdown/table attribute the {@code goal-form} template
     * needs into the model: {@code currencies}, {@code statuses},
     * {@code accounts}, {@code accountsById} (for the type badges and
     * balances) and {@code remainingAllocations} (account id to still
     * allocatable percentage).
     * <p>
     * Submitted percentages in {@code presetPercents} (and the rows already
     * bound to the form) win over the empty defaults, so a rejected form
     * re-renders exactly what the user entered.
     *
     * @param excludeGoalId goal whose own share must not count against the
     *                      available percentage ({@code null} on create)
     * @param presetPercents stored allocation percentages of the goal being
     *                      edited, by account id (empty on create / after
     *                      validation failures)
     */
    private void prepareFormModel(Model model, FinancialGoalFormDto form, Long excludeGoalId,
                                 Map<Long, BigDecimal> presetPercents) {
        // Percentages the user already submitted on a rejected form survive
        // the re-render; the preset (stored) ones fill the edit screen.
        Map<Long, BigDecimal> submittedPercents = percentsOf(form.getAllocations());
        for (Map.Entry<Long, BigDecimal> entry : presetPercents.entrySet()) {
            submittedPercents.putIfAbsent(entry.getKey(), entry.getValue());
        }

        List<Account> accounts = accountService.getAllAccounts();
        List<GoalAllocationRowDto> rows = new ArrayList<>(accounts.size());
        Map<Long, BigDecimal> remainingAllocations = new LinkedHashMap<>();
        Map<Long, Account> accountsById = new LinkedHashMap<>();
        for (Account account : accounts) {
            BigDecimal remaining = financialGoalService
                    .getRemainingAllocatablePercent(account.getId(), excludeGoalId);
            rows.add(new GoalAllocationRowDto(
                    account.getId(),
                    account.getName(),
                    account.getCurrency(),
                    remaining,
                    submittedPercents.get(account.getId())));
            remainingAllocations.put(account.getId(), remaining);
            accountsById.put(account.getId(), account);
        }
        form.setAllocations(rows);

        model.addAttribute("goal", form);
        model.addAttribute("currencies", Currency.values());
        model.addAttribute("statuses", GoalStatus.values());
        model.addAttribute("accounts", accounts);
        model.addAttribute("accountsById", accountsById);
        model.addAttribute("remainingAllocations", remainingAllocations);
    }

    /** The allocation rows as submitted (never {@code null}). */
    private static List<GoalAllocationRowDto> submittedAllocations(FinancialGoalFormDto form) {
        return form.getAllocations() == null ? List.of() : form.getAllocations();
    }

    /** Keeps only the rows with a submitted positive percentage. */
    private static List<GoalAllocationRowDto> positiveRows(List<GoalAllocationRowDto> rows) {
        return rows.stream()
                .filter(row -> row != null
                        && row.getAccountId() != null
                        && row.getAllocationPercent() != null
                        && row.getAllocationPercent().signum() > 0)
                .toList();
    }

    /** Submitted percentages by account id (blank rows skipped). */
    private static Map<Long, BigDecimal> percentsOf(List<GoalAllocationRowDto> rows) {
        Map<Long, BigDecimal> percents = new LinkedHashMap<>();
        if (rows != null) {
            for (GoalAllocationRowDto row : rows) {
                if (row != null && row.getAccountId() != null) {
                    percents.put(row.getAccountId(), row.getAllocationPercent());
                }
            }
        }
        return percents;
    }
}
