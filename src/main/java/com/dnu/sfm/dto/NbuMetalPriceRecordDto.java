package com.dnu.sfm.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.math.BigDecimal;
import java.math.MathContext;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;

/**
 * Data Transfer Object representing one daily banking-metal price record returned
 * by the NBU exchange site API.
 * Target endpoint:
 * <a href="https://bank.gov.ua/NBU_Exchange/exchange_site?start=YYYYMMDD&amp;end=YYYYMMDD&amp;valcode=xau&amp;sort=exchangedate&amp;order=desc&amp;json">...</a>
 * <p>
 * Banking metals are quoted with ISO 4217-style currency codes: XAU (gold),
 * XAG (silver), XPT (platinum) and XPD (palladium). The price is given in UAH
 * <em>per one troy ounce</em> of the metal.
 * <p>
 * The API has changed its quoting convention over the years: older responses
 * carry {@code rate} for a batch of units (e.g. {@code units=10}) while current
 * responses quote a single unit ({@code units=1}). The canonical per-unit price
 * therefore comes from {@code rate_per_unit}, with a {@code rate / units}
 * fallback for legacy payloads where the explicit per-unit field is missing.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record NbuMetalPriceRecordDto(
        /* Official rate date, NBU format "dd.MM.yyyy" (e.g. "06.12.2026"). */
        @JsonProperty("exchangedate")
        @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "dd.MM.yyyy")
        LocalDate exchangeDate,

        /* NBU numeric code of the metal (959 gold, 961 silver, 962 platinum, 964 palladium). */
        @JsonProperty("r030")
        Integer numericCode,

        /* Metal symbol code (e.g. "XAU"). */
        @JsonProperty("cc")
        String valCode,

        /* Ukrainian display name (e.g. "Золото"). */
        @JsonProperty("txt")
        String nameUa,

        /* English display name (e.g. "Gold"); absent in some legacy payloads. */
        @JsonProperty("enname")
        String nameEn,

        /* Quoted price in UAH for {@code units} units of the metal. */
        @JsonProperty("rate")
        BigDecimal rate,

        /*
         * Number of metal units the {@code rate} refers to (1 in current payloads,
         * 10 in some legacy payloads). Never the denominator alone: use
         * {@link #effectiveRatePerUnit()}.
         */
        @JsonProperty("units")
        Integer units,

        /* Price in UAH per one unit (one troy ounce); absent in some legacy payloads. */
        @JsonProperty("rate_per_unit")
        BigDecimal ratePerUnit,

        /* NBU metal group indicator ("3" for banking metals). */
        @JsonProperty("group")
        String group,

        /*
         * Date the price was calculated on, NBU format "dd.MM.yyyy". Kept as a raw
         * string because the field is an empty string in some legacy payloads.
         */
        @JsonProperty("calcdate")
        String calcDate,

        /* Special rate flag; null for regular accounting prices. */
        @JsonProperty("special")
        String special
) {

    private static final MathContext MC = MathContext.DECIMAL64;

    private static final DateTimeFormatter NBU_CALC_DATE = DateTimeFormatter.ofPattern("dd.MM.yyyy");

    /**
     * The canonical price of one unit (one troy ounce) of the metal in UAH:
     * prefers the explicit {@code rate_per_unit} field and falls back to
     * {@code rate / units} for legacy payloads.
     */
    public BigDecimal effectiveRatePerUnit() {
        if (ratePerUnit != null && ratePerUnit.signum() > 0) {
            return ratePerUnit;
        }
        if (rate == null || rate.signum() <= 0) {
            return null;
        }
        BigDecimal divisor = BigDecimal.valueOf(units != null && units > 0 ? units : 1);
        return rate.divide(divisor, MC);
    }

    /**
     * Parses the calculation date tolerantly: empty and null values (found in
     * legacy payloads) yield {@code null} instead of a parse exception.
     */
    public LocalDate toCalcDate() {
        if (calcDate == null || calcDate.isBlank()) {
            return null;
        }
        try {
            return LocalDate.parse(calcDate.trim(), NBU_CALC_DATE);
        } catch (DateTimeParseException ex) {
            return null;
        }
    }

    /**
     * A record is ingestable only when the metal code and the price are present
     * and positive, so that placeholder rows fail the validity check instead of
     * polluting the database.
     */
    public boolean isValid() {
        return valCode != null && !valCode.isBlank()
                && exchangeDate != null
                && effectiveRatePerUnit() != null;
    }
}
