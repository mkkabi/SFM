package com.dnu.sfm.service;

import com.dnu.sfm.dto.MarketPortfolioSummaryDto;
import com.dnu.sfm.dto.MetalHoldingsDto;
import com.dnu.sfm.dto.MetalPerformanceDto;
import com.dnu.sfm.dto.MetalPerformanceUserDto;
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
     * interest - interest is not guaranteed until the deposit is closed at
     * maturity, when the settlement interest (computed dynamically by
     * {@code DepositInterestCalculatorService}) is credited and paid out in one
     * move ({@code DepositAccount.accruedInterest} stays zero and is a lifecycle
     * placeholder only) - so the money totals represent the current amount
     * without interest. Precious metal accounts are excluded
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

    /**
     * The same calculations as {@link #getMetalPerformance()}, but driven by
     * the prices the user entered in "Settings &rarr; Set Metal Prices", for
     * the "Metal Performance (Your Prices)" block of the home screen.
     *
     * <p>The holding is valued at the latest saved user price per gram - the
     * row with the newest date of entry - and the unrealized gain/loss is
     * reported in the very currency that price was provided in. The average
     * purchase price per gram (average cost method over the recorded ADD
     * movements) is likewise expressed in that currency: purchases recorded
     * in the same currency are taken as-is with no conversion, purchases in a
     * different currency are converted at the current NBU exchange rate
     * before averaging.</p>
     *
     * <p>One row is returned per held metal (positive weight, gold first).
     * When the user has not entered a price for a metal, that row carries
     * only the identification and weight ({@code pricePerGram} is
     * {@code null}), so the view can ask the user to enter the price. The
     * cost/gain figures are additionally {@code null} when no purchase is
     * recorded or a needed exchange rate is unavailable.</p>
     *
     * @return one row per held metal (gold first), empty when no metal is held
     */
    List<MetalPerformanceUserDto> getMetalPerformanceWithUserPrices();

    /**
     * Market-price counterpart of {@link #getPortfolioSummary()} for the
     * "Total Balance Market price" block of the home screen: sums the current
     * balances of all money accounts (cash + deposits) grouped by currency
     * and expresses the whole portfolio in every {@link Currency} at the
     * market exchange rates the user entered in "Settings &rarr; Exchange
     * Rates" ({@code MarketCurrencyExchange}); the metal weight of all
     * precious metal accounts is valued at the prices the user entered in
     * "Settings &rarr; Set Metal Prices" ({@code UserMetalPrice}) and is part
     * of every total as well.
     *
     * <p>The same principal-only rules as {@link #getPortfolioSummary()} apply:
     * deposit account balances never include interest (it is not guaranteed
     * until the maturity close settles the payout into cash;
     * {@code DepositAccount.accruedInterest} stays zero as a lifecycle
     * placeholder), and precious metal
     * accounts are excluded from the per-currency money balances - their
     * holdings are valued at the current user prices instead of the recorded
     * purchase-time balances.</p>
     *
     * <p>Each total answers "what is the whole portfolio worth in this
     * currency": the target balance stays as-is, while every other holding is
     * sold for UAH at the buy price of its currency and the target currency
     * is bought at its sell price - the cross rate {@code buy(held) /
     * sell(target)} of the user's latest saved quotes (UAH per 1 unit). With
     * USD quoted 45/47 and EUR quoted 50/55, 100 USD + 150 EUR are worth
     * 259.57 USD, 231.82 EUR and 12,000.00 UAH. When the user entered only
     * one side of a quote, that side is used for both directions; a metal
     * price denominated in a foreign currency follows the same rule with its
     * price currency.</p>
     *
     * @return the market-price portfolio summary; {@code totalByCurrency}
     *         contains an entry only for the currencies the total could be
     *         computed for (a held currency without a usable quote, a target
     *         currency without any quote, or a held metal without a user
     *         price / quoted price currency leaves that currency out);
     *         {@code totalInUah} mirrors {@code totalByCurrency} for UAH and
     *         {@code metalValueInUah} is {@code null} in the same metal
     *         cases; {@code marketRatesConfigured} reports whether the user
     *         has entered any market rate at all
     */
    MarketPortfolioSummaryDto getMarketPricePortfolioSummary();
}
