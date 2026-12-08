package com.dnu.sfm.model;

/**
 * Banking metals published by the NBU exchange site API. Every metal is quoted
 * under its own ISO 4217-style symbol code with a dedicated numeric code:
 * <ul>
 *     <li>XAU - gold (r030 959)</li>
 *     <li>XAG - silver (r030 961)</li>
 *     <li>XPT - platinum (r030 962)</li>
 *     <li>XPD - palladium (r030 964)</li>
 * </ul>
 * The NBU API restriction (a period longer than 3 years combined with more than
 * one currency is blocked) is respected because every fetch requests exactly one
 * code over a bounded date window.
 */
public enum NbuBankingMetal {

    GOLD("XAU", 959),

    SILVER("XAG", 961),

    PLATINUM("XPT", 962),

    PALLADIUM("XPD", 964);

    /** Symbol code used by the NBU API ({@code valcode} request parameter / {@code cc} response field). */
    private final String valCode;

    /** NBU numeric code ({@code r030} response field). */
    private final int numericCode;

    NbuBankingMetal(String valCode, int numericCode) {
        this.valCode = valCode;
        this.numericCode = numericCode;
    }

    public String getValCode() {
        return valCode;
    }

    public int getNumericCode() {
        return numericCode;
    }

    /**
     * Resolves the metal for an API symbol code, case-insensitive.
     *
     * @return the matching metal, or {@code null} when the code is not a NBU banking metal
     */
    public static NbuBankingMetal fromValCode(String valCode) {
        if (valCode == null) {
            return null;
        }
        for (NbuBankingMetal metal : values()) {
            if (metal.valCode.equalsIgnoreCase(valCode.trim())) {
                return metal;
            }
        }
        return null;
    }
}
