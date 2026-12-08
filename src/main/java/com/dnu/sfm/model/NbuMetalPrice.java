package com.dnu.sfm.model;

import com.dnu.sfm.dto.NbuMetalPriceRecordDto;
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
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.Locale;

/**
 * One daily NBU accounting price of a banking metal, stored exactly like the
 * NBU inflation records: fetched once through the client, then persisted as a
 * row keyed by (price date, metal symbol code). The price is the official NBU
 * value in UAH per one troy ounce of the metal.
 */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(
        name = "nbu_metal_price",
        indexes = {
                @Index(name = "idx_nbu_metal_price_valcode_date", columnList = "val_code, price_date")
        },
        uniqueConstraints = {
                @UniqueConstraint(
                        name = "uk_nbu_metal_price_date_valcode",
                        columnNames = {"price_date", "val_code"}
                )
        }
)
public class NbuMetalPrice {

    /** Grams in one troy ounce, used for per-gram conversions. */
    public static final BigDecimal GRAMS_PER_TROY_OUNCE = new BigDecimal("31.1034768");

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /**
     * Official rate date from the API ("exchangedate"), e.g. 2026-12-06.
     */
    @Column(name = "price_date", nullable = false)
    private LocalDate priceDate;

    /**
     * Metal symbol code ("cc" in the API): XAU, XAG, XPT or XPD.
     * Part of the natural business key, therefore mandatory.
     */
    @Column(name = "val_code", length = 10, nullable = false)
    private String valCode;

    /**
     * NBU numeric code ("r030" in the API): 959 gold, 961 silver, 962 platinum, 964 palladium.
     */
    @Column(name = "numeric_code")
    private Integer numericCode;

    /**
     * Ukrainian metal name as delivered by the API ("txt"), e.g. "Золото".
     */
    @Column(name = "name_uk", length = 100)
    private String nameUa;

    /**
     * English metal name as delivered by the API ("enname"), e.g. "Gold".
     * May be null in legacy payloads.
     */
    @Column(name = "name_en", length = 100)
    private String nameEn;

    /**
     * Official price in UAH per one troy ounce of the metal.
     */
    @Column(name = "rate_per_unit", nullable = false, precision = 12, scale = 4)
    private BigDecimal ratePerUnit;

    /**
     * Number of metal units the raw API "rate" refers to (1 today, 10 in legacy
     * payloads); kept for provenance alongside {@link #ratePerUnit}.
     */
    @Column(name = "units")
    private Integer units;

    /**
     * Date the price was calculated on ("calcdate" in the API). Null when the
     * API delivered an empty calculation date (legacy payloads).
     */
    @Column(name = "calc_date")
    private LocalDate calcDate;

    public NbuMetalPrice(LocalDate priceDate, String valCode, Integer numericCode,
                         String nameUa, String nameEn, BigDecimal ratePerUnit,
                         Integer units, LocalDate calcDate) {
        this.priceDate = priceDate;
        this.valCode = valCode;
        this.numericCode = numericCode;
        this.nameUa = nameUa;
        this.nameEn = nameEn;
        this.ratePerUnit = ratePerUnit != null
                ? ratePerUnit.setScale(4, RoundingMode.HALF_EVEN)
                : BigDecimal.ZERO;
        this.units = units;
        this.calcDate = calcDate;
    }

    /**
     * Factory method to convert an NBU metal price DTO into a persistent entity.
     *
     * @throws IllegalStateException if the DTO carries a missing date or valcode,
     *         or a non-positive price, so that bad data fails loudly instead of
     *         being persisted under the wrong key
     */
    public static NbuMetalPrice fromDto(NbuMetalPriceRecordDto dto) {
        if (dto.exchangeDate() == null) {
            throw new IllegalStateException(
                    "Unparseable NBU metal price date - refusing to persist the record");
        }
        if (dto.valCode() == null || dto.valCode().isBlank()) {
            throw new IllegalStateException(
                    "NBU metal price record dated " + dto.exchangeDate() + " is missing the valcode");
        }
        BigDecimal ratePerUnit = dto.effectiveRatePerUnit();
        if (ratePerUnit == null || ratePerUnit.signum() <= 0) {
            throw new IllegalStateException(
                    "NBU metal price record for " + dto.valCode() + " dated " + dto.exchangeDate()
                            + " carries no positive price");
        }

        return new NbuMetalPrice(
                dto.exchangeDate(),
                dto.valCode().trim().toUpperCase(Locale.ROOT),
                dto.numericCode(),
                dto.nameUa(),
                dto.nameEn(),
                ratePerUnit,
                dto.units(),
                dto.toCalcDate()
        );
    }

    /**
     * The same official price expressed per gram (the unit precious-metal
     * accounts in this app are denominated in), derived from the per-ounce
     * accounting price using 31.1034768 grams per troy ounce.
     */
    public BigDecimal getRatePerGram() {
        return ratePerUnit.divide(GRAMS_PER_TROY_OUNCE, 4, RoundingMode.HALF_EVEN);
    }
}
