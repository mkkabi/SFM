package com.dnu.sfm.dto;

import com.dnu.sfm.model.Currency;
import com.dnu.sfm.model.MetalTransaction;
import com.dnu.sfm.model.MetalTransactionType;
import com.dnu.sfm.model.MetalType;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/**
 * Read-only view of a single metal movement, used to render the
 * metal transaction history page of a precious metal account.
 */
public record MetalTransactionDto(
        Long id,
        Long accountId,
        String accountName,
        MetalTransactionType type,
        MetalType metalType,
        BigDecimal weightGrams,
        BigDecimal pricePerGram,
        BigDecimal totalValue,
        Currency currency,
        LocalDate date,
        LocalDateTime timestamp) {

    private static final DateTimeFormatter DISPLAY_FORMAT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    public static MetalTransactionDto from(MetalTransaction transaction) {
        return new MetalTransactionDto(
                transaction.getId(),
                transaction.getAccount().getId(),
                transaction.getAccount().getName(),
                transaction.getType(),
                transaction.getMetalType(),
                transaction.getWeightGrams(),
                transaction.getPricePerGram(),
                transaction.getTotalValue(),
                transaction.getAccount().getCurrency(),
                transaction.getDate(),
                transaction.getTimestamp()
        );
    }

    public String formattedTimestamp() {
        return timestamp != null ? timestamp.format(DISPLAY_FORMAT) : "";
    }

    /** Weight with a direction sign, e.g. "+50.000 g" or "-25.000 g". */
    public String signedWeight() {
        return (type == MetalTransactionType.ADD ? "+" : "-") + weightGrams.toPlainString() + " g";
    }

    /** Human-readable label used by the metal history table. */
    public String typeLabel() {
        return switch (type) {
            case ADD -> "ADDED";
            case WITHDRAW -> "WITHDRAWN";
        };
    }
}
