package com.dnu.sfm.i18n;

import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Central helper for user-facing messages in the current request language.
 * <p>
 * Two use cases:
 * <ol>
 *   <li>Direct lookup of bundle entries: {@link #get(String, Object...)}.</li>
 *   <li>Display-time translation of legacy English strings produced inside the
 *       service layer (exception messages and analytics verdicts). Those texts
 *       are built deep inside the domain code, where no locale is available, so
 *       they are localized here at presentation time via
 *       {@link #translate(String)}: the raw English text is matched against a
 *       catalog of patterns and re-rendered from the message bundle with the
 *       extracted arguments. Unmatched input is returned unchanged.</li>
 * </ol>
 */
@Component
public class UserMessages {

    /** A single raw-text pattern: regex with capture groups mapped to message arguments. */
    private record CatalogEntry(Pattern pattern, String key) {
    }

    private final MessageSource messages;
    private final List<CatalogEntry> catalog = new ArrayList<>();

    public UserMessages(MessageSource messages) {
        this.messages = messages;

        // --- account lookups -------------------------------------------------
        add("^Source account with id (\\d+) not found$", "err.account.notFound.source");
        add("^Target account with id (\\d+) not found$", "err.account.notFound.target");
        add("^Cash account with id (\\d+) not found$", "err.account.notFound.cash");
        add("^Deposit account with id (\\d+) not found$", "err.account.notFound.deposit");
        add("^Account not found with ID: (\\d+)$", "err.account.notFound.generic");

        // --- transfers -------------------------------------------------------
        add("^Cannot transfer funds to the same account: source and target must be different\\.$",
                "err.transfer.sameAccount");
        add("^Transfers can be sent only from cash accounts, but '(.+)' is a deposit account\\.$",
                "err.transfer.sourceNotCash");
        add("^Source account '(.+)' is (\\w+) - transfers are allowed only from ACTIVE accounts$",
                "err.transfer.sourceInactive");
        add("^Target account '(.+)' is (\\w+) - transfers are allowed only to ACTIVE accounts$",
                "err.transfer.targetInactive");
        add("^Deposit account '(.+)' reached its maturity date \\((\\d{4}-\\d{2}-\\d{2})\\) and no longer accepts funds\\. Close the deposit and withdraw the payout instead\\.$",
                "err.transfer.depositMatured");
        add("^Currency mismatch: cannot transfer from '(.+)' \\((\\w+)\\) to '(.+)' \\((\\w+)\\)\\. Transfers are allowed only between accounts of the same currency\\.$",
                "err.transfer.currencyMismatch");
        add("^Insufficient funds: balance of '(.+)' is ([-\\d.,]+) (\\w+), cannot transfer ([\\d.,]+)$",
                "err.transfer.insufficient");
        add("^Transfer amount must be positive$", "err.amount.transferPositive");

        // --- cash accounts ---------------------------------------------------
        add("^Deposit amount must be positive$", "err.amount.depositPositive");
        add("^Withdrawal amount must be positive$", "err.amount.withdrawPositive");
        add("^Cash account '(.+)' is (\\w+) - transactions are only allowed on ACTIVE accounts$",
                "err.cash.inactive");

        // --- precious metal accounts ------------------------------------------
        add("^Precious metal account with id (\\d+) not found$", "err.account.notFound.metal");
        add("^No (gold|silver) account exists - create one first$", "err.metal.noAccount");
        add("^Multiple (gold|silver) accounts exist - choose the account for this movement$",
                "err.metal.multipleAccounts");
        add("^The selected account '(.+)' holds (gold|silver), but this operation requires (gold|silver)$",
                "err.metal.typeMismatch");
        add("^Precious metal account '(.+)' is (\\w+) - movements are only allowed on ACTIVE accounts$",
                "err.metal.inactive");
        add("^Insufficient metal: total weight is ([\\d.,]+) g, cannot withdraw ([\\d.,]+) g$",
                "err.metal.insufficient");
        add("^Metal weight must be positive$", "err.metal.weightPositive");
        add("^Metal weight cannot be negative$", "err.metal.weightNegative");
        add("^Price per gram must be positive$", "err.metal.pricePositive");
        add("^A price per gram is required when the account is created with an initial weight$",
                "err.metal.priceRequiredForInitialWeight");
        add("^The operation date must not be null$", "err.metal.dateRequired");
        add("^Weight, price per gram and date are required for a metal movement$",
                "err.metal.movementFieldsRequired");

        // --- deposit accounts ------------------------------------------------
        add("^Deposit account '(.+)' reached its maturity date \\((\\d{4}-\\d{2}-\\d{2})\\) - deposits are no longer allowed\\. Close the deposit and withdraw the payout instead\\.$",
                "err.deposit.matured");
        add("^Withdrawals are allowed only on or after the maturity date \\((\\d{4}-\\d{2}-\\d{2})\\)\\. Today is (\\d{4}-\\d{2}-\\d{2})$",
                "err.deposit.withdrawOnlyAfterMaturity");
        add("^The deposit '(.+)' can be closed and withdrawn only after the maturity date \\((\\d{4}-\\d{2}-\\d{2})\\)\\. Today is (\\d{4}-\\d{2}-\\d{2})$",
                "err.deposit.closeOnlyAfterMaturity");
        add("^Insufficient funds: balance is ([-\\d.,]+) (\\w+), cannot withdraw ([\\d.,]+)$",
                "err.insufficient.withdraw");
        add("^Cannot pay out a deposit into itself: choose another account to receive the funds\\.$",
                "err.deposit.payoutSelf");
        add("^The payout must be transferred to a cash account, but '(.+)' is a deposit account\\.$",
                "err.deposit.payoutNotCash");
        add("^Target account '(.+)' is (\\w+) - funds can be transferred only to ACTIVE accounts$",
                "err.deposit.targetInactive");
        add("^Currency mismatch: the deposit is in (\\w+) but the target account is in (\\w+)\\. Funds can be transferred only between accounts of the same currency\\.$",
                "err.deposit.currencyMismatch");
        add("^Cannot extend deposit '(.+)': the term between start date \\((\\d{4}-\\d{2}-\\d{2})\\) and maturity date \\((\\d{4}-\\d{2}-\\d{2})\\) must be positive$",
                "err.deposit.extendTerm");
        add("^Deposit account '(.+)' is (\\w+) - transactions are only allowed on ACTIVE accounts$",
                "err.deposit.inactive");

        // --- external data ---------------------------------------------------
        add("^Unable to retrieve official inflation rate for (\\w+) in year (\\d{4})\\. External API (?:is unreachable|call failed) and no cached record exists\\.$",
                "err.inflation.unavailable");
        add("^Unable to retrieve valid exchange rates from NBU for date: (.+)$",
                "err.rates.unavailable");

        // --- financial goals ---------------------------------------------------
        add("^Financial goal not found: (\\d+)$", "err.goal.notFound");
        add("^Target date must be strictly after today - a new goal needs a future deadline\\.$",
                "err.goal.dateFuture");
        add("^Target date must be strictly after the goal's creation date \\((\\d{4}-\\d{2}-\\d{2})\\)\\.$",
                "err.goal.dateAfterCreation");
        add("^Each allocation needs an account id\\.$", "err.goal.accountRequired");
        add("^Account #(\\d+) is listed more than once - merge its shares into a single allocation\\.$",
                "err.goal.duplicateRow");
        add("^Allocation percentage for account '(.+)' must be strictly positive\\.$",
                "err.goal.percentPositive");
        add("^Allocation percentage for account '(.+)' cannot exceed 100\\.$",
                "err.goal.percentMax");
        add("^Account '(.+)' cannot be allocated ([\\d.,]+)%: ([\\d.,]+)% are already assigned to other goals, which would overbook the account to ([\\d.,]+)% \\(100% max\\)\\.$",
                "err.goal.overbooked");
        add("^Allocation percentage for account '(.+)' must be a whole number\\.$",
                "err.goal.percentWholeNumber");

        // --- currency comparison verdicts --------------------------------------
        add("^Holding (\\w+) was the optimal strategy over this timeframe\\.$",
                "verdict.optimal");
        add("^Holding (\\w+) would have yielded ([-\\d.,]+) UAH more \\(([-\\d.,]+)%\\) than holding (\\w+) due to exchange rate changes\\.$",
                "verdict.better");
        add("^Not enough transaction data to determine an outcome\\.$",
                "verdict.noData");
    }

    private void add(String regex, String key) {
        catalog.add(new CatalogEntry(Pattern.compile(regex), key));
    }

    /**
     * Resolves a bundle message for the current request locale
     * (falls back to the key itself when the entry is missing).
     */
    public String get(String key, Object... args) {
        return messages.getMessage(key, args, key, LocaleContextHolder.getLocale());
    }

    /**
     * Localizes a raw English message produced by the service layer.
     * Known patterns are re-rendered from the bundle; anything unknown
     * (e.g. unexpected infrastructure errors) is returned as-is.
     */
    public String translate(String raw) {
        if (raw == null || raw.isBlank()) {
            return raw;
        }
        for (CatalogEntry entry : catalog) {
            Matcher matcher = entry.pattern().matcher(raw);
            if (matcher.matches()) {
                List<Object> args = new ArrayList<>();
                for (int i = 1; i <= matcher.groupCount(); i++) {
                    args.add(matcher.group(i));
                }
                return get(entry.key(), args.toArray());
            }
        }
        return raw;
    }
}
