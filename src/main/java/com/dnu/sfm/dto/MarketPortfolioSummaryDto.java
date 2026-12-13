package com.dnu.sfm.dto;

import com.dnu.sfm.model.Currency;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Map;

/**
 * View-layer snapshot of the total funds held across all accounts, valued at
 * the user's own market prices: the portfolio is expressed in every currency
 * using the buy/sell quotes from "Settings &rarr; Exchange Rates" and the
 * precious metals are valued at the per-gram prices from "Settings &rarr;
 * Set Metal Prices".
 *
 * <p>Only the current principal is aggregated: for deposit accounts the
 * {@code balance} field never contains accrued interest (interest is tracked
 * separately in {@code DepositAccount.accruedInterest}), and precious metal
 * accounts are excluded from the money balances entirely (their recorded
 * {@code balance} reflects purchase-time prices; the metal weight is instead
 * valued at the user prices, see {@code metalValueInUah}), so the totals
 * below represent the current amount without interest.</p>
 *
 * @param balancesByCurrency    principal total per {@link Currency} over the
 *                              money accounts (cash + deposits), always
 *                              present, {@code BigDecimal.ZERO} for
 *                              currencies with no accounts. Precious metal
 *                              accounts are not counted here - their
 *                              holdings are valued separately
 * @param totalByCurrency       whole-portfolio total per target currency:
 *                              the target balance stays as-is, every other
 *                              holding is sold for UAH at the buy price of
 *                              its currency and the target currency is
 *                              bought at its sell price (cross rate
 *                              {@code buy(held) / sell(target)}), metals
 *                              valued at the user prices follow the same
 *                              rule with their price currency. Contains an
 *                              entry only for the currencies the total could
 *                              be computed for
 * @param marketBuyPrices       latest saved market buy price per currency
 *                              (UAH per 1 unit of the currency, what the
 *                              market pays for it); empty when the user has
 *                              entered no rates. UAH never has an entry
 * @param marketSellPrices      latest saved market sell price per currency
 *                              (UAH per 1 unit of the currency, what the
 *                              market charges for it); empty when the user
 *                              has entered no rates. UAH never has an entry
 * @param marketRateDates       rate date the user typed in for the latest
 *                              saved quote of each currency - the dates
 *                              shown for "valued at your rates from ..."
 * @param marketRatesConfigured true when the user has entered at least one
 *                              market rate, false when the "enter your
 *                              market rates" prompt has to be shown
 * @param metalValueInUah       current value of all metal holdings in UAH
 *                              ({@code weight x user price per gram},
 *                              converted at the buy price of the price
 *                              currency, summed over all metals),
 *                              {@code BigDecimal.ZERO} when no precious
 *                              metal account exists, or {@code null} when a
 *                              held metal has no user price / quoted price
 *                              currency
 * @param totalInUah            convenience mirror of {@code totalByCurrency}
 *                              for the base currency UAH, or {@code null}
 *                              when the UAH total could not be computed
 * @param accountCount          number of accounts included in the totals
 *                              (money and precious metal accounts alike)
 */
public record MarketPortfolioSummaryDto(
        Map<Currency, BigDecimal> balancesByCurrency,
        Map<Currency, BigDecimal> totalByCurrency,
        Map<Currency, BigDecimal> marketBuyPrices,
        Map<Currency, BigDecimal> marketSellPrices,
        Map<Currency, LocalDate> marketRateDates,
        boolean marketRatesConfigured,
        BigDecimal metalValueInUah,
        BigDecimal totalInUah,
        long accountCount
) {}
