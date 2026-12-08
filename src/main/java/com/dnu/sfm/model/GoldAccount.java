package com.dnu.sfm.model;

import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Precious metal account that holds physical gold, weighed in grams.
 */
@Getter
@Setter
@Entity
@Table(name = "gold_accounts")
public class GoldAccount extends PreciousMetalAccount {

    public GoldAccount() {
        super();
    }

    public GoldAccount(String name, BigDecimal initialWeight, Currency currency, LocalDate startDate) {
        super(name, MetalType.GOLD, initialWeight, currency, startDate);
    }
}
