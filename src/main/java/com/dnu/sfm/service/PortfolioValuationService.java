package com.dnu.sfm.service;

import com.dnu.sfm.dto.MetalHoldingsDto;
import com.dnu.sfm.dto.MetalPerformanceDto;
import com.dnu.sfm.dto.PortfolioAllocationDto;
import com.dnu.sfm.dto.PortfolioSummaryDto;

import java.util.List;

/**
 * Aggregates the funds held across all accounts and values them in UAH
 * at the current NBU exchange rate; precious metals are valued in UAH
 * at the current NBU accounting prices per gram and included in the
 * grand total as well.
 */
public interface PortfolioValuationService {

    /**
     * Sums the current balances of all money accounts (cash + deposits) grouped
     * by currency and values the whole portfolio in UAH: money balances at the
     * current NBU exchange rates plus the metal weight of all precious metal
     * accounts at the current NBU accounting prices per gram.
     *
     * <p>Only the principal is counted: deposit account balances never include
     * accrued interest (interest is held separately in
     * {@code DepositAccount.accruedInterest}), so the money totals represent
     * the current amount without interest. Precious metal accounts are excluded
     * from the per-currency money balances - their holdings are valued at the
     * current metal prices instead of the recorded purchase-time balances.</p>
     *
     * @return the portfolio summary; {@code totalInUah} is {@code null} when the
     *         NBU rate could not be retrieved for at least one currency or a
     *         held metal has no stored accounting price
     */
    PortfolioSummaryDto getPortfolioSummary();

    /**
     * Splits the portfolio principal between cash and deposit accounts per
     * currency and values each part in UAH at the current NBU exchange rate;
     * precious metal holdings are valued in UAH at the current NBU accounting
     * prices per gram. Feeds the allocation doughnut chart on the home page.
     *
     * <p>The same principal-only rules as {@link #getPortfolioSummary()} apply:
     * deposit accrued interest is never counted, and metal accounts are
     * excluded from the money balances - their weight is valued at the current
     * accounting prices instead.</p>
     *
     * @return the allocation snapshot; {@code cashInUah}, {@code depositsInUah}
     *         and {@code byCurrencyInUah} are {@code null} when the NBU rate
     *         could not be retrieved for at least one currency, and
     *         {@code metalValueInUah} is {@code null} when a held metal has no
     *         stored accounting price ({@code totalInUah} requires both parts
     *         to be valuated)
     */
    PortfolioAllocationDto getPortfolioAllocation();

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

    /**
     * Average purchase price per gram and unrealized gain/loss of the
     * currently held metal per metal type, for the "Metal Performance" block
     * of the home screen.
     *
     * <p>The average purchase price per gram follows the average cost method:
     * the total recorded purchase value of all ADD movements - converted to
     * UAH at the current NBU exchange rate when recorded in a foreign account
     * currency - divided by the total purchased weight, so withdrawals (and
     * the prices recorded with them) never distort the average. The cost basis
     * of the current holding is that average price times the currently held
     * weight; the unrealized gain/loss is the difference between the current
     * NBU value of the holding and this cost basis, in UAH and in percent.</p>
     *
     * <p>Only metals with a positive held weight are returned (fully withdrawn
     * metal has no unrealized gain/loss). {@code costBasisUah} and the
     * gain/loss fields are {@code null} when no purchase is recorded or an
     * exchange rate is unavailable; the gain/loss fields are additionally
     * {@code null} when the metal has no stored NBU accounting price.</p>
     *
     * @return one row per held metal (gold first), empty when no metal is held
     */
    List<MetalPerformanceDto> getMetalPerformance();
}
