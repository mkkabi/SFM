package com.dnu.sfm.service;

import com.dnu.sfm.dto.MetalHoldingsDto;
import com.dnu.sfm.dto.PortfolioSummaryDto;

import java.util.List;

/**
 * Aggregates the funds held across all accounts and values them in UAH
 * at the current NBU exchange rate.
 */
public interface PortfolioValuationService {

    /**
     * Sums the current balances of all accounts grouped by currency and
     * converts the grand total to UAH using the current NBU exchange rate.
     *
     * <p>Only the principal is counted: deposit account balances never include
     * accrued interest (interest is held separately in
     * {@code DepositAccount.accruedInterest}), so the returned totals represent
     * the current amount without interest.</p>
     *
     * @return the portfolio summary; {@code totalInUah} is {@code null} when the
     *         NBU rate could not be retrieved for at least one currency
     */
    PortfolioSummaryDto getPortfolioSummary();

    /**
     * Sums the metal weight held across all precious metal accounts grouped by
     * metal type and values it in UAH at the latest stored NBU accounting
     * price of that metal (per gram).
     *
     * <p>A metal appears in the result when at least one account of that metal
     * exists; the fiat value is {@code null} when the NBU price of the metal
     * is not (yet) stored. Metals without any account are omitted.</p>
     *
     * @return one row per held metal (gold first), empty when no precious
     *         metal account exists
     */
    List<MetalHoldingsDto> getMetalHoldings();
}
