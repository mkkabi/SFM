package com.dnu.sfm.service.impl;

import com.dnu.sfm.dto.MetalPurchaseAggregateDto;
import com.dnu.sfm.dto.MetalTransactionDto;
import com.dnu.sfm.dto.PreciousMetalAccountDto;
import com.dnu.sfm.exception.AccountNotFoundException;
import com.dnu.sfm.exception.InactiveAccountException;
import com.dnu.sfm.model.AccountStatus;
import com.dnu.sfm.model.GoldAccount;
import com.dnu.sfm.model.MetalTransaction;
import com.dnu.sfm.model.MetalTransactionType;
import com.dnu.sfm.model.MetalType;
import com.dnu.sfm.model.PreciousMetalAccount;
import com.dnu.sfm.model.SilverAccount;
import com.dnu.sfm.repository.MetalTransactionRepository;
import com.dnu.sfm.repository.PreciousMetalAccountRepository;
import com.dnu.sfm.service.PreciousMetalAccountService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.List;

/**
 * Default implementation of the precious metal account feature: gold/silver
 * account creation (opening stock registered as the first ADD movement),
 * weight movements with auto-selected single accounts, status changes and the
 * per-account movement history.
 * <p>
 * Every successful movement keeps the two account-level figures in sync with
 * the registered {@link MetalTransaction}: {@code totalWeightGrams} changes by
 * the moved weight and the inherited {@code balance} changes by the value of
 * the movement ({@code weight x price per gram}).
 */
@Service
@RequiredArgsConstructor
@Transactional
public class PreciousMetalAccountServiceImpl implements PreciousMetalAccountService {

    /** Scale of the money value of a movement ({@code weight x price}). */
    private static final int VALUE_SCALE = 2;

    private final PreciousMetalAccountRepository preciousMetalAccountRepository;
    private final MetalTransactionRepository metalTransactionRepository;

    // ------------------------------------------------------------------
    // Creation
    // ------------------------------------------------------------------

    @Override
    @Transactional
    public PreciousMetalAccount createAccount(PreciousMetalAccountDto accountDto) {
        if (accountDto == null || accountDto.metalType() == null) {
            throw new IllegalArgumentException("Metal type must not be null");
        }

        // The concrete subclass fixes the metal type of the account.
        PreciousMetalAccount account = switch (accountDto.metalType()) {
            case GOLD -> new GoldAccount(accountDto.name(), BigDecimal.ZERO,
                    accountDto.currency(), accountDto.startDate());
            case SILVER -> new SilverAccount(accountDto.name(), BigDecimal.ZERO,
                    accountDto.currency(), accountDto.startDate());
        };
        account.setStatus(accountDto.status() != null ? accountDto.status() : AccountStatus.ACTIVE);

        // Opening stock: registered as the first ADD movement, so the recorded
        // balance always reflects weight x purchase price per gram.
        // 1. Validate opening stock before persisting anything
        BigDecimal initialWeight = accountDto.totalWeightGrams();
        boolean hasOpeningStock = initialWeight != null && initialWeight.signum() > 0;
        if (hasOpeningStock && (accountDto.pricePerGram() == null || accountDto.pricePerGram().signum() <= 0)) {
            throw new IllegalArgumentException(
                    "A price per gram is required when the account is created with an initial weight");
        }

        // 2. Persist the account first so it has a database ID
        PreciousMetalAccount savedAccount = preciousMetalAccountRepository.save(account);

        // 3. Register the opening ADD movement against the managed entity
        if (hasOpeningStock) {
            registerMovement(savedAccount, MetalTransactionType.ADD, accountDto.metalType(),
                    initialWeight, accountDto.pricePerGram(), accountDto.startDate());
        }

        return savedAccount;
    }

    // ------------------------------------------------------------------
    // Lookups
    // ------------------------------------------------------------------

    @Override
    @Transactional(readOnly = true)
    public PreciousMetalAccount getAccountById(Long id) {
        return preciousMetalAccountRepository.findById(id)
                .orElseThrow(() -> new AccountNotFoundException(
                        "Precious metal account with id " + id + " not found"));
    }

    @Override
    @Transactional(readOnly = true)
    public List<PreciousMetalAccount> getAllAccounts() {
        return preciousMetalAccountRepository.findAll();
    }

    @Override
    @Transactional(readOnly = true)
    public List<PreciousMetalAccount> getAccountsByMetalType(MetalType metalType) {
        return preciousMetalAccountRepository.findAllByMetalTypeOrderByNameAsc(metalType);
    }

    // ------------------------------------------------------------------
    // Metal movements
    // ------------------------------------------------------------------

    @Override
    @Transactional
    public PreciousMetalAccount addMetal(Long accountId, MetalType metalType,
                                         BigDecimal weightGrams, BigDecimal pricePerGram, LocalDate date) {
        return applyMovement(accountId, metalType, weightGrams, pricePerGram, date,
                MetalTransactionType.ADD);
    }

    @Override
    @Transactional
    public PreciousMetalAccount withdrawMetal(Long accountId, MetalType metalType,
                                              BigDecimal weightGrams, BigDecimal pricePerGram, LocalDate date) {
        return applyMovement(accountId, metalType, weightGrams, pricePerGram, date,
                MetalTransactionType.WITHDRAW);
    }

    // ------------------------------------------------------------------
    // Status
    // ------------------------------------------------------------------

    @Override
    @Transactional
    public PreciousMetalAccount changeAccountStatus(Long id, AccountStatus newStatus) {
        if (newStatus == null) {
            throw new IllegalArgumentException("Account status must not be null");
        }
        PreciousMetalAccount account = getAccountById(id);
        account.setStatus(newStatus);
        return preciousMetalAccountRepository.save(account);
    }

    // ------------------------------------------------------------------
    // History
    // ------------------------------------------------------------------

    @Override
    @Transactional(readOnly = true)
    public List<MetalTransactionDto> getMetalTransactions(Long accountId) {
        PreciousMetalAccount account = getAccountById(accountId);
        return metalTransactionRepository
                .findByAccountIdOrderByDateDescIdDesc(account.getId())
                .stream()
                .map(MetalTransactionDto::from)
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<MetalPurchaseAggregateDto> aggregatePurchasesByMetalAndCurrency() {
        return metalTransactionRepository
                .aggregateMovementsByMetalAndCurrency(MetalTransactionType.ADD);
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    /**
     * Shared body of {@link #addMetal} and {@link #withdrawMetal}: validates
     * the request, resolves and checks the account, applies the weight/value
     * change and registers the movement.
     */
    private PreciousMetalAccount applyMovement(Long accountId, MetalType metalType,
                                               BigDecimal weightGrams, BigDecimal pricePerGram,
                                               LocalDate date, MetalTransactionType type) {
        if (weightGrams == null || weightGrams.signum() <= 0) {
            throw new IllegalArgumentException("Metal weight must be positive");
        }
        if (pricePerGram == null || pricePerGram.signum() <= 0) {
            throw new IllegalArgumentException("Price per gram must be positive");
        }
        if (date == null) {
            throw new IllegalArgumentException("The operation date must not be null");
        }

        PreciousMetalAccount account = resolveAccount(accountId, metalType);
        requireActive(account);

        if (type == MetalTransactionType.WITHDRAW) {
            BigDecimal held = account.getTotalWeightGrams();
            if (held == null || weightGrams.compareTo(held) > 0) {
                throw new IllegalArgumentException("Insufficient metal: total weight is "
                        + (held != null ? held.toPlainString() : "0")
                        + " g, cannot withdraw " + weightGrams.toPlainString() + " g");
            }
        }

        registerMovement(account, type, metalType, weightGrams, pricePerGram, date);
        return preciousMetalAccountRepository.save(account);
    }

    /**
     * Resolves the target account of a movement: the explicitly chosen account
     * (verified against the requested metal) or, when {@code accountId} is
     * null, the single account of that metal - zero or several candidates are
     * an error because the movement would be ambiguous.
     */
    private PreciousMetalAccount resolveAccount(Long accountId, MetalType metalType) {
        if (accountId != null) {
            PreciousMetalAccount account = preciousMetalAccountRepository.findById(accountId)
                    .orElseThrow(() -> new AccountNotFoundException(
                            "Precious metal account with id " + accountId + " not found"));
            if (account.getMetalType() != metalType) {
                throw new IllegalArgumentException("The selected account '" + account.getName()
                        + "' holds " + account.getMetalType().getDisplayName()
                        + ", but this operation requires " + metalType.getDisplayName());
            }
            return account;
        }

        List<PreciousMetalAccount> candidates =
                preciousMetalAccountRepository.findAllByMetalTypeOrderByNameAsc(metalType);
        if (candidates.isEmpty()) {
            throw new IllegalArgumentException(
                    "No " + metalType.getDisplayName() + " account exists - create one first");
        }
        if (candidates.size() > 1) {
            throw new IllegalArgumentException("Multiple " + metalType.getDisplayName()
                    + " accounts exist - choose the account for this movement");
        }
        return candidates.getFirst();
    }

    /** Only ACTIVE accounts accept metal movements. */
    private void requireActive(PreciousMetalAccount account) {
        if (account.getStatus() != AccountStatus.ACTIVE) {
            throw new InactiveAccountException("Precious metal account '" + account.getName()
                    + "' is " + account.getStatus()
                    + " - movements are only allowed on ACTIVE accounts");
        }
    }

    /**
     * Applies one movement to the account (weight and recorded value) and
     * registers it as a {@link MetalTransaction}. ADD credits weight and
     * value, WITHDRAW debits them.
     */
    private void registerMovement(PreciousMetalAccount account,
                                  MetalTransactionType type,
                                  MetalType metalType,
                                  BigDecimal weightGrams,
                                  BigDecimal pricePerGram,
                                  LocalDate date) {
        BigDecimal totalValue = weightGrams.multiply(pricePerGram)
                .setScale(VALUE_SCALE, RoundingMode.HALF_UP);

        if (type == MetalTransactionType.ADD) {
            account.setTotalWeightGrams(account.getTotalWeightGrams().add(weightGrams));
            account.setBalance(account.getBalance().add(totalValue));
        } else {
            account.setTotalWeightGrams(account.getTotalWeightGrams().subtract(weightGrams));
            account.setBalance(account.getBalance().subtract(totalValue));
        }

        MetalTransaction movement = new MetalTransaction(account, type, metalType,
                weightGrams, pricePerGram, totalValue, date);
        metalTransactionRepository.save(movement);
    }
}
