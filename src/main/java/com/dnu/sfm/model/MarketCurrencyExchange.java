package com.dnu.sfm.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * A market exchange rate entered by the user through "Settings &rarr; Exchange
 * Rates": the buy and sell price of one {@link Currency} quoted in the base
 * currency UAH (UAH per one unit of the currency), together with the rate date
 * the user typed in (backdated entries are allowed). The base currency UAH
 * itself is never stored - it has no market rate against itself.
 * <p>
 * Rows are keyed by (currency, rate date): saving rates for the same currency
 * and the same date again updates that row in place, any other date appends a
 * new row. That makes the table a day-granular snapshot of the user's own
 * market quotes, separate from the official {@link NbuExchangeRate} sheet.
 */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(
        name = "market_currency_exchange",
        uniqueConstraints = {
                @UniqueConstraint(
                        name = "uk_market_currency_exchange_currency_date",
                        columnNames = {"currency", "rate_date"}
                )
        }
)
public class MarketCurrencyExchange {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /**
     * The currency the rate belongs to (USD, EUR, ...); the base currency UAH
     * is excluded - it cannot be quoted against itself.
     */
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private Currency currency;

    /**
     * Market buy price: UAH per one unit of {@link #currency} - what the
     * market pays for the currency. Optional until the user fills it in.
     */
    @Column(name = "buy_price", precision = 18, scale = 6)
    private BigDecimal buyPrice;

    /**
     * Market sell price: UAH per one unit of {@link #currency} - what the
     * market charges for the currency. Optional until the user fills it in.
     */
    @Column(name = "sell_price", precision = 18, scale = 6)
    private BigDecimal sellPrice;

    /**
     * Rate date typed by the user for this quote (backdated entries are
     * allowed); the newest rate date of a currency wins when several are
     * stored.
     */
    @Column(name = "rate_date", nullable = false)
    private LocalDate rateDate;

    /** When the record itself was written - "rates last saved" indicator. */
    @Column(name = "saved_at", nullable = false, updatable = false)
    private LocalDateTime savedAt = LocalDateTime.now();

    public MarketCurrencyExchange(Currency currency, BigDecimal buyPrice,
                                  BigDecimal sellPrice, LocalDate rateDate) {
        this.currency = currency;
        this.buyPrice = buyPrice != null
                ? buyPrice.setScale(6, RoundingMode.HALF_UP)
                : null;
        this.sellPrice = sellPrice != null
                ? sellPrice.setScale(6, RoundingMode.HALF_UP)
                : null;
        this.rateDate = rateDate;
        this.savedAt = LocalDateTime.now();
    }

    @Override
    public String toString() {
        return "MarketCurrencyExchange{" +
                "id=" + id +
                ", currency=" + currency +
                ", buyPrice=" + buyPrice +
                ", sellPrice=" + sellPrice +
                ", rateDate=" + rateDate +
                '}';
    }
}
