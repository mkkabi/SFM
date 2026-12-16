package com.dnu.sfm.dto;

import com.dnu.sfm.model.Currency;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Map;

/**
 * View-layer snapshot of the total funds held across all accounts, valued in UAH.
 *
 * <p>Only the current principal is aggregated: for deposit accounts the
 * {@code balance} field never contains interest - interest is not guaranteed
 * until the deposit is closed at maturity, when the settlement interest
 * (computed dynamically by {@code DepositInterestCalculatorService}) is
 * credited and paid out in one move. The {@code DepositAccount.accruedInterest}
 * column is a lifecycle placeholder that stays at zero until the close zeroes
 * it again, never an accumulating figure. Precious metal accounts are excluded
 * from the money balances entirely (their recorded
 * {@code balance} reflects purchase-time prices; the metal weight is instead
 * valued at the current NBU accounting prices, see {@code metalValueInUah}),
 * so the totals below represent the current amount without interest.</p>
 *
 * @param balancesByCurrency principal total per {@link Currency} over the
 *                           money accounts (cash + deposits), always present,
 *                           {@code BigDecimal.ZERO} for currencies with no
 *                           accounts. Precious metal accounts are not counted
 *                           here - their holdings are valued separately
 * @param ratesToUah         NBU rate used per currency, quoted as UAH per 1 unit
 *                           of the currency (e.g. USD -&gt; 41.50); UAH maps to 1.
 *                           May lack entries for currencies whose rate could not
 *                           be retrieved
 * @param totalInUah         grand total of the whole portfolio converted to UAH:
 *                           money balances at the current NBU exchange rates plus
 *                           precious metals at the current NBU accounting prices,
 *                           or {@code null} if at least one currency could not be
 *                           valued or a held metal has no stored accounting price
 * @param metalValueInUah    current NBU value of all metal holdings in UAH
 *                           ({@code weight x accounting price per gram}, summed
 *                           over all metals), {@code BigDecimal.ZERO} when no
 *                           precious metal account exists, or {@code null} when
 *                           a held metal has no stored accounting price
 * @param ratesDate          the date for which the NBU rates were requested
 * @param accountCount       number of accounts included in the totals (money
 *                           and precious metal accounts alike)
 */
public record PortfolioSummaryDto(
        Map<Currency, BigDecimal> balancesByCurrency,
        Map<Currency, BigDecimal> ratesToUah,
        BigDecimal totalInUah,
        BigDecimal metalValueInUah,
        LocalDate ratesDate,
        long accountCount
) {}
