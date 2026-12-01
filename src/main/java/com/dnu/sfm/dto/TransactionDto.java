package com.dnu.sfm.dto;

import com.dnu.sfm.model.Currency;
import com.dnu.sfm.model.Transaction;
import com.dnu.sfm.model.TransactionType;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/**
 * Read-only view of a single transaction, used to render the
 * transaction history page of an account.
 */

public record TransactionDto(
        Long id,
        Long accountId,
        String accountName,
        TransactionType type,
        BigDecimal amount,
        Currency currency,
        BigDecimal balanceAfter,
        BigDecimal amountUah,
        BigDecimal amountUsd,
        BigDecimal amountEur,
        BigDecimal rateUsdToUah,
        BigDecimal rateEurToUah,
        LocalDateTime timestamp) {

    private static final DateTimeFormatter DISPLAY_FORMAT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    public static TransactionDto from(Transaction transaction) {
        return new TransactionDto(
                transaction.getId(),
                transaction.getAccount().getId(),
                transaction.getAccount().getName(),
                transaction.getType(),
                transaction.getAmount(),
                transaction.getCurrency(),
                transaction.getBalanceAfter(),
                transaction.getAmountUah(),
                transaction.getAmountUsd(),
                transaction.getAmountEur(),
                transaction.getRateUsdToUah(),
                transaction.getRateEurToUah(),
                transaction.getTimestamp()
        );
    }

    public String formattedTimestamp() {
        return timestamp != null ? timestamp.format(DISPLAY_FORMAT) : "";
    }

    public String signedAmount() {
        boolean inflow = type == TransactionType.DEPOSIT
                || type == TransactionType.CREDIT
                || type == TransactionType.INTEREST;
        return (inflow ? "+" : "-") + amount.toPlainString() + " " + currency;
    }

    /** Human-readable label used by the transaction history table. */
    public String typeLabel() {
        return switch (type) {
            case DEPOSIT -> "DEPOSIT";
            case WITHDRAWAL -> "WITHDRAWAL";
            case DEBIT -> "TRANSFER OUT (DEBIT)";
            case CREDIT -> "TRANSFER IN (CREDIT)";
            case INTEREST -> "INTEREST EARNED";
        };
    }
}