package com.dnu.sfm.model;

/**
 * Metal held by a {@link PreciousMetalAccount}. Every metal has its own
 * accounts, so a {@link GoldAccount} always carries GOLD and a
 * {@link SilverAccount} always carries SILVER.
 */
public enum MetalType {

    /** Physical gold holdings, weighed in grams. */
    GOLD("gold"),

    /** Physical silver holdings, weighed in grams. */
    SILVER("silver");

    /**
     * Lower-case display name used in user-facing sentences
     * ("No gold account exists - create one first", ...).
     */
    private final String displayName;

    MetalType(String displayName) {
        this.displayName = displayName;
    }

    public String getDisplayName() {
        return displayName;
    }
}
