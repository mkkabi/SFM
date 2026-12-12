package com.dnu.sfm.controller;

import com.dnu.sfm.dto.ExchangeRateRow;
import com.dnu.sfm.dto.ExchangeRatesForm;
import com.dnu.sfm.i18n.UserMessages;
import com.dnu.sfm.model.Currency;
import com.dnu.sfm.model.MarketCurrencyExchange;
import com.dnu.sfm.service.MarketCurrencyExchangeService;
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
import java.util.List;

/**
 * Web layer for "Settings &rarr; Exchange Rates": a form where the user
 * enters their own market buy/sell prices (in the base currency UAH per one
 * unit) for every available {@link Currency} - UAH itself excluded, it is the
 * base currency and has no market rate against itself - together with the
 * rate date of the quotes. Rates are persisted in the
 * {@code market_currency_exchange} table keyed by (currency, rate date):
 * saving a rate for a date that already stores one updates that row in place.
 */
@Controller
@RequestMapping("/settings/exchange-rates")
@RequiredArgsConstructor
public class ExchangeRateSettingsController {

    private final MarketCurrencyExchangeService marketCurrencyExchangeService;
    private final UserMessages messages;

    /** Shows the form pre-filled with the latest saved rate of every currency. */
    @GetMapping
    public String showForm(Model model) {
        if (!model.containsAttribute("form")) {
            model.addAttribute("form", buildForm());
        }
        model.addAttribute("lastSavedAt", marketCurrencyExchangeService.findLastSavedAt().orElse(null));
        return "settings-exchange-rates";
    }

    /**
     * Saves the submitted market rates (buy/sell price per currency, one
     * shared rate date) and returns to the form with a confirmation; rows
     * without any price are skipped, so the user can update only some of the
     * currencies at once. Rates already stored for the submitted date are
     * updated in place instead of creating duplicates.
     */
    @PostMapping
    public String saveRates(@Valid @ModelAttribute("form") ExchangeRatesForm form,
                            BindingResult bindingResult,
                            Model model,
                            RedirectAttributes redirectAttributes) {

        if (bindingResult.hasErrors()) {
            // Re-renders the form with the submitted values and field errors;
            // restore the currency of rows the request did not identify, so
            // the row badges stay labeled while the errors are displayed.
            restoreRowCurrencies(form);
            model.addAttribute("lastSavedAt", marketCurrencyExchangeService.findLastSavedAt().orElse(null));
            return "settings-exchange-rates";
        }

        List<MarketCurrencyExchange> rates = new ArrayList<>();
        for (ExchangeRateRow row : form.getRows()) {
            if (row == null || row.getCurrency() == null
                    || row.getBuyPrice() == null && row.getSellPrice() == null) {
                continue;
            }
            rates.add(new MarketCurrencyExchange(
                    row.getCurrency(),
                    row.getBuyPrice(),
                    row.getSellPrice(),
                    form.getRateDate()));
        }

        int saved = marketCurrencyExchangeService.saveRates(rates);
        if (saved == 0) {
            redirectAttributes.addFlashAttribute("warningMessage",
                    messages.get("settings.exchangeRates.nothingEntered"));
        } else {
            redirectAttributes.addFlashAttribute("successMessage",
                    messages.get("settings.exchangeRates.saved",
                            form.getRateDate(), saved));
        }

        return "redirect:/settings/exchange-rates";
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    /**
     * Restores the currency of every bound row that the request did not
     * identify: the controller builds the rows in enum order (base UAH
     * skipped), so the index maps back onto the same currency.
     */
    private static void restoreRowCurrencies(ExchangeRatesForm form) {
        List<Currency> currencies = availableCurrencies();
        List<ExchangeRateRow> rows = form.getRows();
        for (int i = 0; i < rows.size(); i++) {
            ExchangeRateRow row = rows.get(i);
            if (row != null && row.getCurrency() == null && i < currencies.size()) {
                row.setCurrency(currencies.get(i));
            }
        }
    }

    /**
     * Builds one pre-filled row per available currency (enum order, base UAH
     * skipped): the buy/sell inputs default to the latest saved rate of the
     * currency, so a resubmission only touches the fields the user changes.
     */
    private ExchangeRatesForm buildForm() {
        List<ExchangeRateRow> rows = new ArrayList<>();
        for (Currency currency : availableCurrencies()) {
            ExchangeRateRow row = new ExchangeRateRow(currency);
            marketCurrencyExchangeService.findLatestForCurrency(currency).ifPresent(saved -> {
                row.setSavedBuyPrice(saved.getBuyPrice());
                row.setSavedSellPrice(saved.getSellPrice());
                row.setSavedRateDate(saved.getRateDate());
                row.setBuyPrice(saved.getBuyPrice());
                row.setSellPrice(saved.getSellPrice());
            });
            rows.add(row);
        }
        return new ExchangeRatesForm(rows);
    }

    /** Every currency of the app the user can quote, base currency UAH excluded. */
    private static List<Currency> availableCurrencies() {
        List<Currency> currencies = new ArrayList<>();
        for (Currency currency : Currency.values()) {
            if (currency != Currency.UAH) {
                currencies.add(currency);
            }
        }
        return currencies;
    }
}
