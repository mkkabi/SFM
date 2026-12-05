package com.dnu.sfm.model;

import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Precious metal account that holds physical silver, weighed in grams.
 */
@Getter
@Setter
@Entity
@Table(name = "silver_accounts")
public class SilverAccount extends PreciousMetalAccount {

    public SilverAccount() {
        super();
    }

    public SilverAccount(String name, BigDecimal initialWeight, Currency currency, LocalDate startDate) {
        super(name, MetalType.SILVER, initialWeight, currency, startDate);
    }
}
