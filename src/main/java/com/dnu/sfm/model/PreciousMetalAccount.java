package com.dnu.sfm.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * An account that tracks a physical precious metal holding (gold or silver)
 * by weight instead of money alone.
 * <p>
 * The {@code id} and {@code name} fields are inherited from {@link Account};
 * {@link #totalWeightGrams} is the metal-specific holding tracked here.
 * <p>
 * Besides the weight, the inherited {@code balance} keeps the money value of
 * the current holding: every ADD movement credits {@code weight x price per
 * gram} to it and every WITHDRAW debits the withdrawn value, so the accounts
 * overview can show both the grams and their recorded value side by side.
 * The metal type of an account is fixed by its concrete subclass
 * ({@link GoldAccount} / {@link SilverAccount}) and mirrored in
 * {@link #metalType} for querying and display.
 */
@Getter
@Setter
@Entity
@Table(name = "precious_metal_accounts")
public abstract class PreciousMetalAccount extends Account {

    /**
     * Total weight of the metal currently held, in grams
     * (milligram precision). Changes only through registered
     * {@link MetalTransaction} movements.
     */
    @Column(nullable = false, precision = 14, scale = 3)
    private BigDecimal totalWeightGrams = BigDecimal.ZERO;

    /**
     * Metal held by this account (GOLD or SILVER). Derived from the concrete
     * subclass and kept as a column so the metal can be queried and displayed
     * without instanceof checks.
     */
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private MetalType metalType;

    public PreciousMetalAccount() {
        super();
    }

    /**
     * Creates a new precious metal account.
     *
     * @param name             account name
     * @param metalType        metal held (GOLD or SILVER)
     * @param initialWeight    opening weight in grams (may be zero)
     * @param currency         currency in which prices per gram are recorded
     * @param startDate        opening date of the account
     */
    public PreciousMetalAccount(String name,
                                MetalType metalType,
                                BigDecimal initialWeight,
                                Currency currency,
                                LocalDate startDate) {
        super(name, BigDecimal.ZERO, currency);
        if (metalType == null) {
            throw new IllegalArgumentException("Metal type must not be null");
        }
        if (initialWeight != null && initialWeight.signum() < 0) {
            throw new IllegalArgumentException("Metal weight cannot be negative");
        }
        this.metalType = metalType;
        this.totalWeightGrams = initialWeight != null ? initialWeight : BigDecimal.ZERO;
        setStartDate(startDate);
    }

    /**
     * Convenience label for logs and messages, e.g. "GoldAccount 'Gold Bars'".
     */
    public String describe() {
        return getClass().getSimpleName() + " '" + getName() + "'";
    }
}
