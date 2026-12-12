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
 * A metal price entered by the user through "Settings &rarr; Set Metal Prices":
 * the price per gram of one {@link MetalType}, the currency the price is
 * denominated in and the date of entry the user typed in (backdated entries
 * are allowed).
 * <p>
 * Rows are keyed by (metal type, entry date): saving a price for the same
 * metal and the same date again updates that row in place, any other date
 * appends a new row. The valuation with user prices ("Metal Performance
 * (Your Prices)" on the home screen) always reads the latest stored price of
 * every metal - the one with the newest entry date - and reports when the
 * prices were last saved.
 */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(
        name = "user_metal_price",
        uniqueConstraints = {
                @UniqueConstraint(
                        name = "uk_user_metal_price_metal_date",
                        columnNames = {"metal_type", "entry_date"}
                )
        }
)
public class UserMetalPrice {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** The metal this price belongs to (GOLD or SILVER). */
    @Enumerated(EnumType.STRING)
    @Column(name = "metal_type", nullable = false, length = 10)
    private MetalType metalType;

    /** Price per gram entered by the user, in {@link #currency}. */
    @Column(name = "price_per_gram", nullable = false, precision = 19, scale = 4)
    private BigDecimal pricePerGram;

    /** Currency the price is denominated in (USD, EUR or UAH). */
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private Currency currency;

    /**
     * Date of entry typed by the user for this price (backdated entries are
     * allowed); the newest entry date of a metal wins when several are stored.
     */
    @Column(name = "entry_date", nullable = false)
    private LocalDate entryDate;

    /** When the record itself was written - "prices last saved" indicator. */
    @Column(name = "saved_at", nullable = false, updatable = false)
    private LocalDateTime savedAt = LocalDateTime.now();

    public UserMetalPrice(MetalType metalType, BigDecimal pricePerGram,
                          Currency currency, LocalDate entryDate) {
        this.metalType = metalType;
        this.pricePerGram = pricePerGram != null
                ? pricePerGram.setScale(4, RoundingMode.HALF_UP)
                : null;
        this.currency = currency;
        this.entryDate = entryDate;
        this.savedAt = LocalDateTime.now();
    }
}
