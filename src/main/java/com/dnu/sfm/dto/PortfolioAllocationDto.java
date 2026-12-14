package com.dnu.sfm.dto;

import com.dnu.sfm.model.Currency;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Map;

/**
 * View-layer snapshot of the portfolio composition used by the home-page
 * allocation doughnut chart: the principal split between cash and deposit
 * accounts per currency plus the current value of the precious metal holdings.
 *
 * <p>The same principal-only rules as {@link PortfolioSummaryDto} apply: for
 * deposit accounts the {@code balance} field never contains interest (it is
 * not guaranteed until the maturity close settles the payout into cash; the
 * {@code DepositAccount.accruedInterest} column stays zero as a lifecycle
 * placeholder), and precious metal accounts are excluded from the money balances entirely
 * (their holdings are valued at the current NBU accounting prices, see
 * {@code metalValueInUah}), so the totals represent the current amount without
 * interest.</p>
 *
 * @param cashByCurrency     principal per {@link Currency} held on cash
 *                           accounts, always present, {@code BigDecimal.ZERO}
 *                           for currencies with no cash accounts
 * @param depositsByCurrency principal per {@link Currency} locked in deposit
 *                           accounts, always present, {@code BigDecimal.ZERO}
 *                           for currencies with no deposit accounts
 * @param ratesToUah         NBU rate used per currency, quoted as UAH per 1 unit
 *                           of the currency (e.g. USD -&gt; 41.50); UAH maps to 1
 * @param byCurrencyInUah    cash + deposits per currency converted to UAH at
 *                           the current NBU exchange rates, or {@code null}
 *                           when at least one currency could not be valued
 * @param cashInUah          all cash converted to UAH, or {@code null} when at
 *                           least one currency could not be valued
 * @param depositsInUah      all deposit principal converted to UAH, or
 *                           {@code null} when at least one currency could not
 *                           be valued
 * @param metalValueInUah    current NBU value of all metal holdings in UAH
 *                           ({@code weight x accounting price per gram}, summed
 *                           over all metals), {@code BigDecimal.ZERO} when no
 *                           precious metal account exists, or {@code null} when
 *                           a held metal has no stored accounting price
 * @param totalInUah         grand total of the whole portfolio in UAH: cash +
 *                           deposits + metals, or {@code null} when either the
 *                           money part or the metal part cannot be valued
 * @param ratesDate          the date for which the NBU rates were requested
 */
public record PortfolioAllocationDto(
        Map<Currency, BigDecimal> cashByCurrency,
        Map<Currency, BigDecimal> depositsByCurrency,
        Map<Currency, BigDecimal> ratesToUah,
        Map<Currency, BigDecimal> byCurrencyInUah,
        BigDecimal cashInUah,
        BigDecimal depositsInUah,
        BigDecimal metalValueInUah,
        BigDecimal totalInUah,
        LocalDate ratesDate
) {}
