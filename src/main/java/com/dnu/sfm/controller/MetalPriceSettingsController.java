package com.dnu.sfm.controller;

import com.dnu.sfm.dto.MetalPriceRow;
import com.dnu.sfm.dto.MetalPricesForm;
import com.dnu.sfm.i18n.UserMessages;
import com.dnu.sfm.model.Currency;
import com.dnu.sfm.model.MetalType;
import com.dnu.sfm.model.UserMetalPrice;
import com.dnu.sfm.service.UserMetalPriceService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Web layer for "Settings &rarr; Set Metal Prices": a form where the user
 * enters their own price per gram for every {@link MetalType}, together with
 * the date of entry and the currency the price is denominated in. The prices
 * are persisted and drive the "Metal Performance (Your Prices)" block of the
 * home screen.
 */
@Controller
@RequestMapping("/settings/metal-prices")
@RequiredArgsConstructor
public class MetalPriceSettingsController {

    private final UserMetalPriceService userMetalPriceService;
    private final UserMessages messages;

    /** Shows the form pre-filled with the latest saved price of every metal. */
    @GetMapping
    public String showForm(Model model) {
        if (!model.containsAttribute("form")) {
            model.addAttribute("form", buildForm());
        }
        model.addAttribute("lastSavedAt", userMetalPriceService.findLastSavedAt().orElse(null));
        populateValCodes(model);
        return "settings-metal-prices";
    }

    /**
     * Saves the submitted prices (price + currency per metal, one shared date
     * of entry) and returns to the form with a confirmation; rows without a
     * price are skipped, so the user can update only some of the metals.
     */
    @PostMapping
    public String savePrices(@Valid @ModelAttribute("form") MetalPricesForm form,
                             BindingResult bindingResult,
                             Model model,
                             RedirectAttributes redirectAttributes) {

        if (bindingResult.hasErrors()) {
            // Re-renders the form with the submitted values and field errors;
            // restore the metal of rows the request did not identify, so the
            // row badges stay labeled while the errors are displayed.
            restoreRowMetals(form);
            model.addAttribute("lastSavedAt", userMetalPriceService.findLastSavedAt().orElse(null));
            populateValCodes(model);
            return "settings-metal-prices";
        }

        List<UserMetalPrice> prices = new ArrayList<>();
        for (MetalPriceRow row : form.getRows()) {
            if (row == null || row.getMetalType() == null || row.getPricePerGram() == null) {
                continue;
            }
            prices.add(new UserMetalPrice(
                    row.getMetalType(),
                    row.getPricePerGram(),
                    row.getCurrency() != null ? row.getCurrency() : Currency.UAH,
                    form.getEntryDate()));
        }

        int saved = userMetalPriceService.savePrices(prices);
        if (saved == 0) {
            redirectAttributes.addFlashAttribute("warningMessage",
                    messages.get("settings.metalPrices.nothingEntered"));
        } else {
            redirectAttributes.addFlashAttribute("successMessage",
                    messages.get("settings.metalPrices.saved",
                            form.getEntryDate(), saved));
        }

        return "redirect:/settings/metal-prices";
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    /** NBU banking-metal symbol per metal for the row badges (XAU / XAG). */
    private void populateValCodes(Model model) {
        Map<MetalType, String> valCodes = new EnumMap<>(MetalType.class);
        for (MetalType metalType : MetalType.values()) {
            valCodes.put(metalType, nbuValCode(metalType));
        }
        model.addAttribute("metalValCodes", valCodes);
    }

    /** The NBU banking-metal symbol code a {@link MetalType} is quoted under. */
    private static String nbuValCode(MetalType metalType) {
        return switch (metalType) {
            case GOLD -> "XAU";
            case SILVER -> "XAG";
        };
    }

    /**
     * Restores the metal of every bound row that the request did not
     * identify: the controller builds the rows in enum order, so the index
     * maps back onto the same metal.
     */
    private static void restoreRowMetals(MetalPricesForm form) {
        MetalType[] metalTypes = MetalType.values();
        List<MetalPriceRow> rows = form.getRows();
        for (int i = 0; i < rows.size(); i++) {
            MetalPriceRow row = rows.get(i);
            if (row != null && row.getMetalType() == null && i < metalTypes.length) {
                row.setMetalType(metalTypes[i]);
            }
        }
    }

    /**
     * Builds one pre-filled row per metal (enum order, gold first): the price
     * and currency inputs default to the latest saved price of the metal, the
     * currency falls back to the app's base currency UAH.
     */
    private MetalPricesForm buildForm() {
        List<MetalPriceRow> rows = new ArrayList<>();
        for (MetalType metalType : MetalType.values()) {
            UserMetalPrice saved = userMetalPriceService.findLatestForMetal(metalType).orElse(null);
            MetalPriceRow row = new MetalPriceRow(
                    metalType,
                    saved != null && saved.getCurrency() != null
                            ? saved.getCurrency()
                            : Currency.UAH);
            if (saved != null) {
                row.setSavedPricePerGram(saved.getPricePerGram());
                row.setSavedCurrency(saved.getCurrency());
                row.setSavedEntryDate(saved.getEntryDate());
                row.setPricePerGram(saved.getPricePerGram());
            }
            rows.add(row);
        }
        return new MetalPricesForm(rows);
    }
}
