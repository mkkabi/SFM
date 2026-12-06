package com.dnu.sfm.service.impl;

import com.dnu.sfm.dto.BalanceHistoryDto;
import com.dnu.sfm.dto.BalanceHistoryDto.BalanceStepDto;
import com.dnu.sfm.exception.AccountNotFoundException;
import com.dnu.sfm.model.Account;
import com.dnu.sfm.model.Currency;
import com.dnu.sfm.model.MetalTransaction;
import com.dnu.sfm.model.MetalTransactionType;
import com.dnu.sfm.model.MetalType;
import com.dnu.sfm.model.PreciousMetalAccount;
import com.dnu.sfm.model.Transaction;
import com.dnu.sfm.model.TransactionType;
import com.dnu.sfm.repository.AccountRepository;
import com.dnu.sfm.repository.MetalTransactionRepository;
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

    /**
     * Display scale of a metal step: the series unit is grams, and the metal
     * weight is stored with milligram precision.
     */
    private static final int METAL_SCALE = 3;

    /** Payload of an account without any balance-changing records yet. */
    private static final BalanceHistoryDto EMPTY_HISTORY =
            new BalanceHistoryDto(List.of(), Map.of());

    private final TransactionRepository transactionRepository;
    private final MetalTransactionRepository metalTransactionRepository;
    private final AccountRepository accountRepository;

    @Override
    public BalanceHistoryDto getAccountBalanceHistory(Long accountId) {
        Account account = accountRepository.findById(accountId)
                .orElseThrow(() -> new AccountNotFoundException(
                        "Account with id " + accountId + " not found"));

        if (account instanceof PreciousMetalAccount) {
            return metalAccountHistory(accountId);
        }
        return moneyAccountHistory(accountId, account.getCurrency());
    }

    /**
     * Money series of one cash/deposit account: EVERY transaction touching
     * the account changes its own balance - deposits, withdrawals, both legs
     * of transfers and credited interest - so unlike the home page total no
     * type is filtered out. Each step carries the balance snapshot the ledger
     * stored right after the transaction, which is the authoritative recorded
     * value; a cumulative fallback covers rows without a snapshot.
     */
    private BalanceHistoryDto moneyAccountHistory(Long accountId, Currency currency) {
        List<Transaction> transactions = transactionRepository
                .findByAccountIdOrderByTimestampAscIdAsc(accountId);

        List<BalanceStepDto> steps = new ArrayList<>();
        BigDecimal balance = BigDecimal.ZERO;

        for (Transaction tx : transactions) {
            if (tx == null || tx.getType() == null) {
                continue;
            }
            balance = tx.getBalanceAfter() != null
                    ? tx.getBalanceAfter()
                    : balance.add(signedAmount(tx));
            steps.add(new BalanceStepDto(
                    tx.getTimestamp().toLocalDate(),
                    balance.setScale(DISPLAY_SCALE, RoundingMode.HALF_EVEN)));
        }

        if (steps.isEmpty()) {
            return EMPTY_HISTORY;
        }
        String code = (currency != null ? currency : Currency.USD).name();
        return new BalanceHistoryDto(List.of(code), Map.of(code, List.copyOf(steps)));
    }

    /**
     * Gram series of one precious metal account: ADD credits the moved
     * weight, WITHDRAW debits it, each step on the user-entered movement
     * date - the same semantics the home page metal series use, restricted
     * to a single account.
     */
    private BalanceHistoryDto metalAccountHistory(Long accountId) {
        List<MetalTransaction> movements = metalTransactionRepository
                .findByAccountIdOrderByDateAscIdAsc(accountId);

        List<BalanceStepDto> steps = new ArrayList<>();
        BigDecimal totalGrams = BigDecimal.ZERO;
        MetalType metalType = null;

        for (MetalTransaction movement : movements) {
            if (movement == null || movement.getType() == null
                    || movement.getWeightGrams() == null || movement.getMetalType() == null) {
                continue;
            }
            metalType = movement.getMetalType();
            totalGrams = totalGrams.add(signedWeight(movement));
            steps.add(new BalanceStepDto(
                    movement.getDate(),
                    totalGrams.setScale(METAL_SCALE, RoundingMode.HALF_EVEN)));
        }

        if (steps.isEmpty() || metalType == null) {
            return EMPTY_HISTORY;
        }
        String code = metalValCode(metalType);
        return new BalanceHistoryDto(List.of(code), Map.of(code, List.copyOf(steps)));
    }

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

        // Precious metal holdings follow the fiat currencies: one series per
        // held metal (XAU gold first, XAG silver), carrying the TOTAL GRAMS
        // held across all accounts of that metal after each movement.
        addMetalSeries(byCode);

        return new BalanceHistoryDto(List.copyOf(byCode.keySet()), byCode);
    }

    /**
     * Builds the metal series and appends them to {@code byCode} under the NBU
     * banking-metal symbol codes (XAU, XAG). Only metals with at least one
     * registered movement appear, so an empty metal ledger adds no buttons to
     * the chart switcher.
     */
    private void addMetalSeries(Map<String, List<BalanceStepDto>> byCode) {
        List<MetalTransaction> movements = metalTransactionRepository.findAll();

        for (MetalType metalType : MetalType.values()) {
            List<MetalTransaction> metalMovements = movements.stream()
                    .filter(movement -> movement != null && movement.getMetalType() == metalType)
                    .filter(movement -> movement.getType() != null && movement.getWeightGrams() != null)
                    .sorted(Comparator.comparing(MetalTransaction::getDate)
                            .thenComparing(MetalTransaction::getId))
                    .toList();
            if (metalMovements.isEmpty()) {
                continue;
            }

            List<BalanceStepDto> steps = new ArrayList<>();
            BigDecimal totalGrams = BigDecimal.ZERO;

            for (MetalTransaction movement : metalMovements) {
                totalGrams = totalGrams.add(signedWeight(movement));
                steps.add(new BalanceStepDto(
                        movement.getDate(),
                        totalGrams.setScale(METAL_SCALE, RoundingMode.HALF_EVEN)));
            }

            byCode.put(metalValCode(metalType), steps);
        }
    }

    /** ADD credits weight, WITHDRAW debits it. */
    private BigDecimal signedWeight(MetalTransaction movement) {
        BigDecimal weight = movement.getWeightGrams();
        return movement.getType() == MetalTransactionType.WITHDRAW ? weight.negate() : weight;
    }

    /** The NBU banking-metal symbol a {@link MetalType} is quoted under. */
    private static String metalValCode(MetalType metalType) {
        return switch (metalType) {
            case GOLD -> "XAU";
            case SILVER -> "XAG";
        };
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
