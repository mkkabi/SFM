package com.dnu.sfm.controller;

import com.dnu.sfm.dto.AddMetalForm;
import com.dnu.sfm.dto.PreciousMetalAccountDto;
import com.dnu.sfm.exception.AccountNotFoundException;
import com.dnu.sfm.exception.InactiveAccountException;
import com.dnu.sfm.i18n.UserMessages;
import com.dnu.sfm.model.AccountStatus;
import com.dnu.sfm.model.MetalTransactionType;
import com.dnu.sfm.model.MetalType;
import com.dnu.sfm.model.PreciousMetalAccount;
import com.dnu.sfm.service.PreciousMetalAccountService;
import jakarta.validation.Valid;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * Web layer for precious metal accounts: creation of gold/silver accounts,
 * the "Add Metal" flow (account chosen by the user or automatically when only
 * one account of the metal exists), per-account management and the metal
 * movement history.
 */
@Controller
@RequestMapping("/precious-metal-accounts")
public class PreciousMetalAccountController {

    private final PreciousMetalAccountService preciousMetalAccountService;
    private final UserMessages messages;

    // Spring will automatically inject PreciousMetalAccountService here
    public PreciousMetalAccountController(PreciousMetalAccountService preciousMetalAccountService,
                                          UserMessages messages) {
        this.preciousMetalAccountService = preciousMetalAccountService;
        this.messages = messages;
    }

    // ------------------------------------------------------------------
    // Create account (gold or silver)
    // ------------------------------------------------------------------

    @GetMapping("/new")
    public String showCreateAccountForm(Model model) {
        model.addAttribute("account", new PreciousMetalAccountDto());
        return "add-precious-metal-account";
    }

    @PostMapping("/new")
    public String createAccount(
            @Valid @ModelAttribute("account") PreciousMetalAccountDto accountDto,
            BindingResult bindingResult,
            RedirectAttributes redirectAttributes) {

        if (bindingResult.hasErrors()) {
            // Re-renders the form with the submitted values and field errors
            return "add-precious-metal-account";
        }

        try {
            preciousMetalAccountService.createAccount(accountDto);
        } catch (IllegalArgumentException ex) {
            // e.g. initial weight without a purchase price
            redirectAttributes.addFlashAttribute("errorMessage", messages.translate(ex.getMessage()));
            return "redirect:/precious-metal-accounts/new";
        }

        redirectAttributes.addFlashAttribute("successMessage",
                messages.get("msg.metal.created", accountDto.name()));

        return "redirect:/accounts";
    }

    // ------------------------------------------------------------------
    // Add / withdraw metal (account chosen explicitly or automatically)
    // ------------------------------------------------------------------

    @GetMapping("/add-metal")
    public String showAddMetalForm(Model model) {
        model.addAttribute("form", new AddMetalForm());
        populateMetalAccounts(model);
        return "add-metal";
    }

    @PostMapping("/add-metal")
    public String addMetal(
            @Valid @ModelAttribute("form") AddMetalForm form,
            BindingResult bindingResult,
            Model model,
            RedirectAttributes redirectAttributes) {

        if (bindingResult.hasErrors()) {
            // Re-renders the form with the submitted values and field errors
            populateMetalAccounts(model);
            return "add-metal";
        }

        try {
            applyMovement(form);
        } catch (AccountNotFoundException | InactiveAccountException | IllegalArgumentException ex) {
            redirectAttributes.addFlashAttribute("errorMessage", messages.translate(ex.getMessage()));
            return "redirect:/precious-metal-accounts/add-metal";
        }

        redirectAttributes.addFlashAttribute("successMessage", buildMovementMessage(form));

        return "redirect:/accounts";
    }

    // ------------------------------------------------------------------
    // Manage a single precious metal account
    // ------------------------------------------------------------------

    /**
     * Shows the update form for a single precious metal account:
     * add/withdraw metal and change the account status.
     */
    @GetMapping("/{id}/update")
    public String showUpdateAccountForm(@PathVariable Long id, Model model) {
        PreciousMetalAccount account = preciousMetalAccountService.getAccountById(id);
        model.addAttribute("account", account);
        return "update-precious-metal-account";
    }

    /**
     * Applies the requested changes to the precious metal account:
     * an optional ADD/WITHDRAW movement and/or a status change.
     */
    @PostMapping("/{id}/update")
    public String updateAccount(
            @PathVariable Long id,
            @RequestParam(required = false) MetalTransactionType operation,
            @RequestParam(required = false) BigDecimal weightGrams,
            @RequestParam(required = false) BigDecimal pricePerGram,
            @RequestParam(required = false) LocalDate date,
            @RequestParam(required = false) AccountStatus status,
            RedirectAttributes redirectAttributes) {

        try {
            PreciousMetalAccount account = preciousMetalAccountService.getAccountById(id);
            StringBuilder result = new StringBuilder();

            // 1. Metal movement (optional)
            if (operation != null) {
                if (weightGrams == null || pricePerGram == null || date == null) {
                    throw new IllegalArgumentException(
                            "Weight, price per gram and date are required for a metal movement");
                }
                if (operation == MetalTransactionType.ADD) {
                    preciousMetalAccountService.addMetal(id, account.getMetalType(),
                            weightGrams, pricePerGram, date);
                    result.append(messages.get("msg.metal.added",
                            weightGrams, account.getMetalType().getDisplayName(),
                            account.getName(), date)).append(" ");
                } else {
                    preciousMetalAccountService.withdrawMetal(id, account.getMetalType(),
                            weightGrams, pricePerGram, date);
                    result.append(messages.get("msg.metal.withdrew",
                            weightGrams, account.getMetalType().getDisplayName(),
                            account.getName(), date)).append(" ");
                }
            }

            // 2. Status change (optional)
            if (status != null && status != account.getStatus()) {
                preciousMetalAccountService.changeAccountStatus(id, status);
                result.append(messages.get("msg.cash.statusChanged",
                        messages.get("common.status." + status.name().toLowerCase())));
            }

            if (result.isEmpty()) {
                redirectAttributes.addFlashAttribute("warningMessage", messages.get("msg.noChanges"));
            } else {
                redirectAttributes.addFlashAttribute("successMessage", result.toString().trim());
            }

            return "redirect:/accounts";

        } catch (AccountNotFoundException | InactiveAccountException | IllegalArgumentException ex) {
            // Back to the update form with the error shown next to the account data
            redirectAttributes.addFlashAttribute("errorMessage", messages.translate(ex.getMessage()));
            return "redirect:/precious-metal-accounts/{id}/update";
        }
    }

    // ------------------------------------------------------------------
    // Metal movement history
    // ------------------------------------------------------------------

    /**
     * Shows all metal movements (add/withdraw) registered with the account,
     * newest first.
     */
    @GetMapping("/{id}/transactions")
    public String showMetalTransactions(@PathVariable Long id, Model model,
                                        RedirectAttributes redirectAttributes) {
        try {
            PreciousMetalAccount account = preciousMetalAccountService.getAccountById(id);

            model.addAttribute("account", account);
            model.addAttribute("transactions", preciousMetalAccountService.getMetalTransactions(id));

            return "metal-transactions";

        } catch (AccountNotFoundException ex) {
            redirectAttributes.addFlashAttribute("errorMessage", messages.translate(ex.getMessage()));
            return "redirect:/accounts";
        }
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    /** Applies the add/withdraw requested on the Add Metal form. */
    private void applyMovement(AddMetalForm form) {
        if (form.operation() == MetalTransactionType.ADD) {
            preciousMetalAccountService.addMetal(
                    form.accountId(), form.metalType(), form.weightGrams(), form.pricePerGram(), form.date());
        } else {
            preciousMetalAccountService.withdrawMetal(
                    form.accountId(), form.metalType(), form.weightGrams(), form.pricePerGram(), form.date());
        }
    }

    /** Builds the flash message shown after a successful metal movement. */
    private String buildMovementMessage(AddMetalForm form) {
        if (form.operation() == MetalTransactionType.ADD) {
            return messages.get("msg.metal.added", form.weightGrams(),
                    form.metalType().getDisplayName(), accountNameFrom(form), form.date());
        }
        return messages.get("msg.metal.withdrew", form.weightGrams(),
                form.metalType().getDisplayName(), accountNameFrom(form), form.date());
    }

    /** Resolves the account name for the flash message (movement already applied). */
    private String accountNameFrom(AddMetalForm form) {
        if (form.accountId() != null) {
            try {
                return preciousMetalAccountService.getAccountById(form.accountId()).getName();
            } catch (AccountNotFoundException ignored) {
                // fall through to the metal type label
            }
        }
        // Auto-selected account: fetch the single candidate of that metal
        List<PreciousMetalAccount> candidates = preciousMetalAccountService.getAccountsByMetalType(form.metalType());
        return candidates.size() == 1 ? candidates.getFirst().getName() : form.metalType().name();
    }

    /** Feeds the dropdowns of the Add Metal form. */
    private void populateMetalAccounts(Model model) {
        model.addAttribute("metalTypes", MetalType.values());
        model.addAttribute("operations", MetalTransactionType.values());
        model.addAttribute("metalAccounts", preciousMetalAccountService.getAllAccounts());
    }
}
