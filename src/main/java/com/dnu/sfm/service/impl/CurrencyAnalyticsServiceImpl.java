package com.dnu.sfm.service.impl;

import com.dnu.sfm.dto.AccountCurrencyComparisonDto;
import com.dnu.sfm.dto.CurrencyOutcomeDto;
import com.dnu.sfm.model.Account;
import com.dnu.sfm.model.AccountStatus;
import com.dnu.sfm.model.Currency;
import com.dnu.sfm.model.DepositAccount;
import com.dnu.sfm.model.Transaction;
import com.dnu.sfm.model.TransactionType;
import com.dnu.sfm.repository.AccountRepository;
import com.dnu.sfm.repository.TransactionRepository;
import com.dnu.sfm.service.CurrencyAnalyticsService;
import com.dnu.sfm.service.ExchangeRateProviderService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class CurrencyAnalyticsServiceImpl implements CurrencyAnalyticsService {

    private final AccountRepository accountRepository;
    private final TransactionRepository transactionRepository;
    private final ExchangeRateProviderService rateProviderService;

    @Override
    public AccountCurrencyComparisonDto compareCurrencyOutcomes(Long accountId) {
        Account account = accountRepository.findById(accountId)
                .orElseThrow(() -> new IllegalArgumentException("Account not found with ID: " + accountId));

        List<Transaction> transactions = transactionRepository.findByAccountIdOrderByTimestampDescIdDesc(accountId);

        boolean closedDeposit = account.getStatus() == AccountStatus.CLOSED
                && account instanceof DepositAccount;

        // The close payout is the DEBIT leg that emptied the deposit at close,
        // tagged with the shared transfer reference. Its amount is the money the
        // user actually received (principal + net interest). Deposits cannot be
        // transfer sources, so this leg can only originate from the close flow.
        List<Transaction> payoutLegs = transactions.stream()
                .filter(tx -> closedDeposit
                        && tx.getType() == TransactionType.DEBIT
                        && tx.getTransferRef() != null)
                .toList();

        boolean closedWithPayout = !payoutLegs.isEmpty();

        // 1. Replay ledger to obtain pure principal in each currency jar
        BigDecimal counterfactualUsd = BigDecimal.ZERO;
        BigDecimal counterfactualEur = BigDecimal.ZERO;
        BigDecimal counterfactualUah = BigDecimal.ZERO;

        for (Transaction tx : transactions) {
            // Exclude the close-deposit payout transfer leg so it is not treated as a user withdrawal.
            if (closedDeposit && tx.getType() == TransactionType.DEBIT && tx.getTransferRef() != null) {
                continue;
            }

            // Interest credited to the account (recorded at close) is earnings,
            // not principal - keep the jars principal-only.
            if (tx.getType() == TransactionType.INTEREST) {
                continue;
            }

            // Inflows: initial balance/deposits and incoming transfers.
            // Outflows: withdrawals and outgoing transfers.
            BigDecimal sign = (tx.getType() == TransactionType.DEPOSIT || tx.getType() == TransactionType.CREDIT)
                    ? BigDecimal.ONE
                    : BigDecimal.valueOf(-1);

            counterfactualUsd = counterfactualUsd.add(sign.multiply(tx.getAmountUsd()));
            counterfactualEur = counterfactualEur.add(sign.multiply(tx.getAmountEur()));
            counterfactualUah = counterfactualUah.add(sign.multiply(tx.getAmountUah()));
        }

        // 2. Determine the actual result of the strategy
        // For a closed deposit with its payout leg, the balance was zeroed, so
        // the actual result of the strategy is the payout the user received at
        // close (principal + net interest). Without a payout leg (anomalous
        // ledger) or for active accounts the balance is used as before.
        BigDecimal actualPrincipal = closedWithPayout
                ? payoutLegs.getFirst().getAmount()
                : account.getBalance();

        // 3. Fetch current exchange rates for valuation today
        Map<String, BigDecimal> todayRates = rateProviderService.getEffectiveRatesForDate(LocalDate.now());
        BigDecimal todayRateUsd = todayRates.get("USD");
        BigDecimal todayRateEur = todayRates.get("EUR");

        // Value of each pure currency position today in UAH
        BigDecimal valUsdInUah = counterfactualUsd.multiply(todayRateUsd).setScale(2, RoundingMode.HALF_EVEN);
        BigDecimal valEurInUah = counterfactualEur.multiply(todayRateEur).setScale(2, RoundingMode.HALF_EVEN);
        BigDecimal valUahInUah = counterfactualUah.setScale(2, RoundingMode.HALF_EVEN);

        // Baseline actual principal valued today in UAH
        BigDecimal actualValInUah = switch (account.getCurrency()) {
            case USD -> actualPrincipal.multiply(todayRateUsd).setScale(2, RoundingMode.HALF_EVEN);
            case EUR -> actualPrincipal.multiply(todayRateEur).setScale(2, RoundingMode.HALF_EVEN);
            case UAH -> actualPrincipal.setScale(2, RoundingMode.HALF_EVEN);
        };

        // 4. Build pure FX comparison list. For a closed deposit the account-
        // currency row is pinned to the actual payout (it IS the actual result,
        // so its difference is zero); only foreign-currency rows stay counterfactual.
        boolean pinUsd = closedWithPayout && account.getCurrency() == Currency.USD;
        boolean pinEur = closedWithPayout && account.getCurrency() == Currency.EUR;
        boolean pinUah = closedWithPayout && account.getCurrency() == Currency.UAH;

        List<CurrencyOutcomeDto> alternatives = new ArrayList<>();
        alternatives.add(createOutcome("USD", pinUsd ? actualPrincipal : counterfactualUsd,
                pinUsd ? actualValInUah : valUsdInUah, actualValInUah));
        alternatives.add(createOutcome("EUR", pinEur ? actualPrincipal : counterfactualEur,
                pinEur ? actualValInUah : valEurInUah, actualValInUah));
        alternatives.add(createOutcome("UAH", pinUah ? actualPrincipal : counterfactualUah,
                pinUah ? actualValInUah : valUahInUah, actualValInUah));

        // 5. Generate verdict based strictly on foreign exchange appreciation
        String verdict = buildVerdict(account.getCurrency().name(), alternatives);

        return new AccountCurrencyComparisonDto(
                account.getId(),
                account.getName(),
                account.getCurrency().name(),
                closedWithPayout,
                actualPrincipal.setScale(2, RoundingMode.HALF_EVEN),
                actualValInUah,
                alternatives,
                verdict
        );
    }

    private CurrencyOutcomeDto createOutcome(String currency, BigDecimal nominal, BigDecimal valueInUahToday, BigDecimal actualUah) {
        BigDecimal diffUah = valueInUahToday.subtract(actualUah);
        BigDecimal pctDiff = BigDecimal.ZERO;
        if (actualUah.signum() > 0) {
            pctDiff = diffUah.divide(actualUah, 4, RoundingMode.HALF_EVEN)
                    .multiply(BigDecimal.valueOf(100))
                    .setScale(2, RoundingMode.HALF_EVEN);
        }
        return new CurrencyOutcomeDto(
                currency,
                nominal.setScale(2, RoundingMode.HALF_EVEN),
                valueInUahToday,
                diffUah,
                pctDiff
        );
    }

    private String buildVerdict(String currentCurrency, List<CurrencyOutcomeDto> outcomes) {
        CurrencyOutcomeDto best = outcomes.stream()
                .max(Comparator.comparing(CurrencyOutcomeDto::valueInBaseCurrencyToday))
                .orElse(null);

        if (best != null && best.currencyCode().equalsIgnoreCase(currentCurrency)) {
            return "Holding " + currentCurrency + " was the optimal strategy over this timeframe.";
        } else if (best != null) {
            return "Holding " + best.currencyCode() + " would have yielded "
                    + best.differenceVersusActualUah().abs() + " UAH more ("
                    + best.percentageDifferenceVersusActual().abs() + "%) than holding "
                    + currentCurrency + " due to exchange rate changes.";
        }
        return "Not enough transaction data to determine an outcome.";
    }
}