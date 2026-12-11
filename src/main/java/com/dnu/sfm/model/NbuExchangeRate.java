package com.dnu.sfm.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Locale;

/**
 * One daily NBU exchange rate row, persisted exactly like the NBU metal
 * prices and inflation records: fetched once through the client, then stored
 * as a row keyed by (rate date, currency code). All later reads - including
 * transactions recorded for past dates - are served from this table first,
 * so the NBU API is only called when the database has no usable data.
 *
 * The rate is the official NBU value in UAH per one unit of the currency.
 */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(
        name = "nbu_exchange_rate",
        indexes = {
                @Index(name = "idx_nbu_exchange_rate_valcode_date", columnList = "val_code, rate_date")
        },
        uniqueConstraints = {
                @UniqueConstraint(
                        name = "uk_nbu_exchange_rate_date_valcode",
                        columnNames = {"rate_date", "val_code"}
                )
        }
)
public class NbuExchangeRate {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /**
     * Official rate date from the API ("exchangedate"), e.g. 2026-12-09.
     */
    @Column(name = "rate_date", nullable = false)
    private LocalDate rateDate;

    /**
     * ISO currency symbol code ("cc" in the API): USD, EUR, PLN, GBP...
     * Part of the natural business key, therefore mandatory.
     */
    @Column(name = "val_code", length = 10, nullable = false)
    private String valCode;

    /**
     * NBU numeric code ("r030" in the API): 840 USD, 978 EUR, 985 PLN...
     */
    @Column(name = "numeric_code")
    private Integer numericCode;

    /**
     * Currency name as delivered by the API ("txt"), e.g. "Долар США".
     */
    @Column(name = "name_uk", length = 100)
    private String nameUa;

    /**
     * Official NBU rate: UAH per one unit of the currency.
     */
    @Column(name = "rate", nullable = false, precision = 18, scale = 6)
    private BigDecimal rate;

    public NbuExchangeRate(LocalDate rateDate, String valCode, Integer numericCode,
                           String nameUa, BigDecimal rate) {
        this.rateDate = rateDate;
        this.valCode = valCode;
        this.numericCode = numericCode;
        this.nameUa = nameUa;
        this.rate = rate;
    }

    /**
     * Factory method to convert an API-shaped {@link ExchangeRate} DTO into a
     * persistent entity.
     *
     * @param fallbackDate date used when the DTO carries no "exchangedate"
     *                     (normally the date the API was queried for)
     * @throws IllegalStateException if the resulting row would have no date,
     *         no currency code or a non-positive rate, so that bad data fails
     *         loudly instead of being persisted under the wrong key
     */
    public static NbuExchangeRate fromDto(ExchangeRate dto, LocalDate fallbackDate) {
        LocalDate rateDate = dto.getExchangeDate() != null ? dto.getExchangeDate() : fallbackDate;
        if (rateDate == null) {
            throw new IllegalStateException(
                    "Unparseable NBU exchange rate date - refusing to persist the record");
        }
        if (dto.getCurrencyCode() == null || dto.getCurrencyCode().isBlank()) {
            throw new IllegalStateException(
                    "NBU exchange rate record dated " + rateDate + " is missing the currency code");
        }
        if (dto.getRate() == null || dto.getRate().signum() <= 0) {
            throw new IllegalStateException(
                    "NBU exchange rate record for " + dto.getCurrencyCode() + " dated " + rateDate
                            + " carries no positive rate");
        }

        return new NbuExchangeRate(
                rateDate,
                dto.getCurrencyCode().trim().toUpperCase(Locale.ROOT),
                dto.getNumericCode(),
                dto.getCurrencyName(),
                dto.getRate()
        );
    }

    /**
     * Maps the stored row back onto the API-shaped DTO so that presentation
     * code (home page rates widget) can keep working with the familiar fields.
     */
    public ExchangeRate toDto() {
        return new ExchangeRate(numericCode, nameUa, rate, valCode, rateDate, null);
    }

    @Override
    public String toString() {
        return "NbuExchangeRate{" +
                "id=" + id +
                ", rateDate=" + rateDate +
                ", valCode='" + valCode + '\'' +
                ", rate=" + rate +
                '}';
    }
}
