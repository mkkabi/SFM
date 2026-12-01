package com.dnu.sfm.service.impl;

import com.dnu.sfm.dto.BalanceHistoryDto;
import com.dnu.sfm.dto.BalanceHistoryDto.BalanceStepDto;
import com.dnu.sfm.model.Currency;
import com.dnu.sfm.model.Transaction;
import com.dnu.sfm.model.TransactionType;
import com.dnu.sfm.repository.TransactionRepository;
import com.dnu.sfm.service.BalanceHistoryService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class BalanceHistoryServiceImpl implements BalanceHistoryService {

    /**
     * Only these transaction types move money into or out of the user's
     * holdings, i.e. change the TOTAL across all accounts:
     * <ul>
     *   <li>{@code DEPOSIT} - money added from the outside world</li>
     *   <li>{@code WITHDRAWAL} - money taken out to the outside world</li>
     *   <li>{@code INTEREST} - earnings credited by a deposit (e.g. at close)</li>
     * </ul>
     * Transfer legs ({@code DEBIT}/{@code CREDIT}, including the deposit-close
     * payout) are excluded: they only relocate money between the user's own
     * accounts, so the total is unchanged and plotting them would corrupt the
     * step function.
     */
    private static final Set<TransactionType> BALANCE_CHANGING_TYPES = EnumSet.of(
            TransactionType.DEPOSIT,
            TransactionType.WITHDRAWAL,
            TransactionType.INTEREST);

    private static final int DISPLAY_SCALE = 2;

    private final TransactionRepository transactionRepository;

    @Override
    public BalanceHistoryDto getBalanceHistory() {
        List<Transaction> transactions = transactionRepository.findAll();

        // EnumMap keeps the Currency declaration order, so the switcher buttons
        // on the home page render in a stable, natural order
        Map<Currency, List<BalanceStepDto>> stepsByCurrency = new EnumMap<>(Currency.class);

        for (Currency currency : Currency.values()) {
            List<BalanceStepDto> steps = buildSteps(transactions, currency);
            if (!steps.isEmpty()) {
                stepsByCurrency.put(currency, steps);
            }
        }

        Map<String, List<BalanceStepDto>> byCode = new LinkedHashMap<>();
        stepsByCurrency.forEach((currency, steps) -> byCode.put(currency.name(), steps));

        return new BalanceHistoryDto(List.copyOf(byCode.keySet()), byCode);
    }

    /**
     * Builds the ordered step list for one currency: transactions sorted by
     * time (id as the tiebreaker for same-instant rows), each step carrying
     * the cumulative balance after the transaction.
     */
    private List<BalanceStepDto> buildSteps(List<Transaction> transactions, Currency currency) {
        List<Transaction> currencyTransactions = transactions.stream()
                .filter(tx -> tx.getCurrency() == currency)
                .filter(tx -> tx.getType() != null && BALANCE_CHANGING_TYPES.contains(tx.getType()))
                .sorted(Comparator.comparing(Transaction::getTimestamp)
                        .thenComparing(Transaction::getId))
                .toList();

        List<BalanceStepDto> steps = new ArrayList<>();
        BigDecimal total = BigDecimal.ZERO;

        for (Transaction tx : currencyTransactions) {
            total = total.add(signedAmount(tx));
            steps.add(new BalanceStepDto(
                    tx.getTimestamp().toLocalDate(),
                    total.setScale(DISPLAY_SCALE, RoundingMode.HALF_EVEN)));
        }

        return steps;
    }

    private BigDecimal signedAmount(Transaction tx) {
        BigDecimal amount = tx.getAmount() != null ? tx.getAmount() : BigDecimal.ZERO;
        return tx.getType() == TransactionType.WITHDRAWAL ? amount.negate() : amount;
    }
}
