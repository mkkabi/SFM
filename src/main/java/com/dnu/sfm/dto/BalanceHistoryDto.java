package com.dnu.sfm.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * Payload for the per-currency balance history chart on the home page.
 * <p>
 * {@code stepsByCurrency} maps a series code to the ordered step list of the
 * balance function: every step carries the transaction date and the TOTAL
 * holdings under that code (across all accounts) right after the transaction.
 * Only transactions that move money into or out of the user's holdings shape
 * the function: {@code DEPOSIT}, {@code WITHDRAWAL} and {@code INTEREST}
 * (credited deposit earnings). Transfer legs between the user's own accounts
 * are deliberately excluded - they move money around without changing the
 * total, so the switcher lists only codes that have at least one such
 * transaction.
 * <p>
 * Besides the fiat currencies (USD, EUR, UAH), the map holds one series per
 * precious metal the user actually holds, keyed by the NBU banking-metal
 * symbol code (XAU for gold, XAG for silver). A metal step carries the total
 * WEIGHT in grams held across all accounts of that metal right after a
 * registered movement: every ADD raises the total, every WITHDRAW lowers it.
 */
public record BalanceHistoryDto(
        List<String> currencies,
        Map<String, List<BalanceStepDto>> stepsByCurrency
) {

    /**
     * One step of the balance function: the total holdings in the currency or
     * metal (grams) after the transaction recorded on {@code date}.
     */
    public record BalanceStepDto(LocalDate date, BigDecimal balanceAfter) {
    }
}
