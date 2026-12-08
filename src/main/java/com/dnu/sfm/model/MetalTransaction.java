package com.dnu.sfm.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * A single metal movement (add or withdraw) made with a
 * {@link PreciousMetalAccount}.
 * <p>
 * Every successful add/withdrawal applied by {@code PreciousMetalAccountService}
 * is registered here, so the app can show the full metal history of any
 * account: the weight moved, the price per gram it was valued at, the date
 * the metal was physically added or withdrawn and the type of metal.
 */
@Setter
@Getter
@Entity
@Table(name = "metal_transactions")
public class MetalTransaction {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "account_id", nullable = false)
    private PreciousMetalAccount account;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private MetalTransactionType type;

    /** Type of metal moved (GOLD or SILVER). */
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private MetalType metalType;

    /** Weight of the metal moved, in grams (milligram precision). */
    @Column(nullable = false, precision = 14, scale = 3)
    private BigDecimal weightGrams;

    /** Price per gram applied to the movement, in the account currency. */
    @Column(nullable = false, precision = 19, scale = 4)
    private BigDecimal pricePerGram;

    /** Total value of the movement: {@code weightGrams x pricePerGram}. */
    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal totalValue;

    /**
     * Date entered by the user for when the metal was physically added or
     * withdrawn (backdated entries are allowed).
     */
    @Column(nullable = false, updatable = false)
    private LocalDate date;

    /** When the record itself was created. */
    @Column(nullable = false, updatable = false)
    private LocalDateTime timestamp = LocalDateTime.now();

    public MetalTransaction() {
    }

    public MetalTransaction(PreciousMetalAccount account,
                            MetalTransactionType type,
                            MetalType metalType,
                            BigDecimal weightGrams,
                            BigDecimal pricePerGram,
                            BigDecimal totalValue,
                            LocalDate date) {
        this.account = account;
        this.type = type;
        this.metalType = metalType;
        this.weightGrams = weightGrams;
        this.pricePerGram = pricePerGram;
        this.totalValue = totalValue;
        this.date = date;
    }
}
