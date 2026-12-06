package com.dnu.sfm.service;

import com.dnu.sfm.dto.BalanceHistoryDto;

/**
 * Builds the per-currency balance history plotted on the home page:
 * a step function of the TOTAL holdings in each currency over time,
 * and the per-account history plotted on the account transactions pages.
 */
public interface BalanceHistoryService {

    /**
     * Computes the step list per currency from the transaction ledger.
     *
     * @return the available currencies (each with at least one step) and the
     *         balance-after-transaction steps for every currency
     */
    BalanceHistoryDto getBalanceHistory();

    /**
     * Computes the step list of ONE account for the chart on its
     * transactions page.
     * <p>
     * Money accounts (cash/deposit): every transaction that touches the
     * account shapes the series - deposits, withdrawals, both transfer legs
     * and credited interest - and each step carries the balance recorded in
     * the ledger right after that transaction. Unlike the home page total,
     * transfers between the user's own accounts DO change a single account's
     * balance, so they are plotted here.
     * <p>
     * Precious metal accounts: the series is the physical holding in GRAMS
     * after each registered movement, keyed by the NBU banking-metal symbol
     * (XAU, XAG) - the same unit the metal series of the home page chart use.
     *
     * @param accountId id of the account
     * @return a payload with a single series (the account currency or metal
     *         symbol); the series list is empty when the account has no
     *         balance-changing records yet
     * @throws com.dnu.sfm.exception.AccountNotFoundException when no account
     *         with the given id exists
     */
    BalanceHistoryDto getAccountBalanceHistory(Long accountId);
}
