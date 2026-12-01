package com.dnu.sfm.service;

import com.dnu.sfm.dto.BalanceHistoryDto;

/**
 * Builds the per-currency balance history plotted on the home page:
 * a step function of the TOTAL holdings in each currency over time.
 */
public interface BalanceHistoryService {

    /**
     * Computes the step list per currency from the transaction ledger.
     *
     * @return the available currencies (each with at least one step) and the
     *         balance-after-transaction steps for every currency
     */
    BalanceHistoryDto getBalanceHistory();
}
