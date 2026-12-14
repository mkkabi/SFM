package com.dnu.sfm.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDate;

@Getter
@Setter
@Entity
@Table(name = "deposit_accounts")
public class DepositAccount extends Account {

    // TODO
    // needs to recalculate interest on term extension

    /**
     * Annual nominal interest rate as a percentage (e.g., 5.50 for 5.50% p.a.).
     */
    @Column(nullable = false, precision = 7, scale = 4)
    private BigDecimal interestRate;

    /**
     * Withholding tax rate as a percentage on earned interest (e.g., 5.0000 for 5%).
     */
    @Column(nullable = false, precision = 7, scale = 4)
    private BigDecimal taxRate = BigDecimal.ZERO;

    /**
     * Maturity date when the principal and interest become unlocked.
     */
    @Column(nullable = false)
    private LocalDate maturityDate;

    /**
     * Lifecycle placeholder for credited interest, kept at zero in the
     * current model: settlement interest is <b>not</b> stored here but
     * computed dynamically from the transaction ledger by
     * {@code DepositInterestCalculatorService} at payout time (it is not
     * guaranteed until the maturity close). The close
     * ({@code DepositAccountServiceImpl#closeDepositAccountAndTransfer})
     * credits the net interest to the balance as a dedicated INTEREST
     * transaction and zeroes this column; no other code path writes a
     * non-zero value, so nothing accumulates here.
     */
    @Column(nullable = false, precision = 19, scale = 4)
    private BigDecimal accruedInterest = BigDecimal.ZERO;


    public DepositAccount() {
        super();
    }

    public DepositAccount(
            String name,
            BigDecimal initialDeposit,
            Currency currency,
            BigDecimal interestRate,
            BigDecimal taxRate,
            LocalDate startDate,
            LocalDate maturityDate
    ) {
        super(name, initialDeposit, currency);

        if (maturityDate == null || startDate == null || maturityDate.isBefore(startDate)) {
            throw new IllegalArgumentException("Maturity date must be after the start date.");
        }
        if (interestRate == null || interestRate.compareTo(BigDecimal.ZERO) < 0) {
            throw new IllegalArgumentException("Interest rate cannot be negative.");
        }
        if (taxRate == null || taxRate.compareTo(BigDecimal.ZERO) < 0) {
            throw new IllegalArgumentException("Tax rate cannot be negative.");
        }

        this.interestRate = interestRate;
        this.taxRate = taxRate;
        setStartDate(startDate);
        this.maturityDate = maturityDate;
    }

}