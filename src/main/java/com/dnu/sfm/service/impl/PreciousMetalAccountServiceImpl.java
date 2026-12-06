package com.dnu.sfm.service.impl;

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
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.List;

/**
 * Manages precious metal accounts (gold / silver) and their physical metal
 * movements. Every successful movement updates the account weight and its
 * recorded value in one transaction and is registered as a
 * {@link MetalTransaction}, so the full history stays reconstructable.
 * <p>
 * Error messages are plain English strings matched by the
 * {@code UserMessages} translation catalog at presentation time
 * (see the {@code err.metal.*} bundle entries).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PreciousMetalAccountServiceImpl implements PreciousMetalAccountService {

    private final PreciousMetalAccountRepository preciousMetalAccountRepository;
    private final MetalTransactionRepository metalTransactionRepository;

    // ------------------------------------------------------------------
    // Account lifecycle
    // ------------------------------------------------------------------

    @Override
    @Transactional
    public PreciousMetalAccount createAccount(PreciousMetalAccountDto accountDto) {
        MetalType metalType = accountDto.metalType();
        if (metalType == null) {
            throw new IllegalArgumentException("Metal type must not be null");
        }

        BigDecimal initialWeight = accountDto.totalWeightGrams() != null
                ? accountDto.totalWeightGrams()
                : BigDecimal.ZERO;
        BigDecimal pricePerGram = accountDto.pricePerGram();
        if (initialWeight.signum() > 0 && (pricePerGram == null || pricePerGram.signum() <= 0)) {
            throw new IllegalArgumentException(
                    "A price per gram is required when the account is created with an initial weight");
        }

        // Accounts always start empty; the opening stock, when present, is
        // registered below as the first ADD movement so weight and value are
        // only ever changed through registered transactions.
        PreciousMetalAccount account = switch (metalType) {
            case GOLD -> new GoldAccount(accountDto.name(), BigDecimal.ZERO,
                    accountDto.currency(), accountDto.startDate());
            case SILVER -> new SilverAccount(accountDto.name(), BigDecimal.ZERO,
                    accountDto.currency(), accountDto.startDate());
        };
        account.setStatus(accountDto.status() != null ? accountDto.status() : AccountStatus.ACTIVE);
        account = preciousMetalAccountRepository.save(account);

        if (initialWeight.signum() > 0) {
            registerMovement(account, MetalTransactionType.ADD, metalType,
                    initialWeight, pricePerGram, accountDto.startDate());
            account = preciousMetalAccountRepository.save(account);
        }

        log.info("Created {} {}", metalType.getDisplayName(), account.describe());
        return account;
    }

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

    @Override
    @Transactional
    public PreciousMetalAccount changeAccountStatus(Long id, AccountStatus newStatus) {
        PreciousMetalAccount account = getAccountById(id);
        account.setStatus(newStatus);
        PreciousMetalAccount saved = preciousMetalAccountRepository.save(account);
        log.info("Changed status of {} to {}", saved.describe(), newStatus);
        return saved;
    }

    // ------------------------------------------------------------------
    // Metal movements
    // ------------------------------------------------------------------

    @Override
    @Transactional
    public PreciousMetalAccount addMetal(Long accountId, MetalType metalType,
                                         BigDecimal weightGrams, BigDecimal pricePerGram, LocalDate date) {
        return applyMovement(accountId, metalType, MetalTransactionType.ADD, weightGrams, pricePerGram, date);
    }

    @Override
    @Transactional
    public PreciousMetalAccount withdrawMetal(Long accountId, MetalType metalType,
                                              BigDecimal weightGrams, BigDecimal pricePerGram, LocalDate date) {
        return applyMovement(accountId, metalType, MetalTransactionType.WITHDRAW, weightGrams, pricePerGram, date);
    }

    @Override
    @Transactional(readOnly = true)
    public List<MetalTransactionDto> getMetalTransactions(Long accountId) {
        // Guard first so an unknown account fails with the documented exception
        getAccountById(accountId);
        return metalTransactionRepository.findByAccountIdOrderByDateDescIdDesc(accountId).stream()
                .map(MetalTransactionDto::from)
                .toList();
    }

    // ------------------------------------------------------------------
    // Internals
    // ------------------------------------------------------------------

    private PreciousMetalAccount applyMovement(Long accountId, MetalType metalType,
                                               MetalTransactionType type, BigDecimal weightGrams,
                                               BigDecimal pricePerGram, LocalDate date) {
        // Validation runs before any repository access so bad input never
        // touches the database
        validateMovement(weightGrams, pricePerGram, date);

        PreciousMetalAccount account = resolveAccount(accountId, metalType);
        ensureActive(account);
        if (type == MetalTransactionType.WITHDRAW) {
            ensureSufficientMetal(account, weightGrams);
        }

        registerMovement(account, type, metalType, weightGrams, pricePerGram, date);
        PreciousMetalAccount saved = preciousMetalAccountRepository.save(account);

        log.info("Registered {} of {} {} g on {}",
                type.name().toLowerCase(), weightGrams.toPlainString(),
                metalType.getDisplayName(), account.getName());
        return saved;
    }

    private void validateMovement(BigDecimal weightGrams, BigDecimal pricePerGram, LocalDate date) {
        if (weightGrams == null || pricePerGram == null) {
            throw new IllegalArgumentException(
                    "Weight, price per gram and date are required for a metal movement");
        }
        if (date == null) {
            throw new IllegalArgumentException("The operation date must not be null");
        }
        if (weightGrams.signum() <= 0) {
            throw new IllegalArgumentException("Metal weight must be positive");
        }
        if (pricePerGram.signum() <= 0) {
            throw new IllegalArgumentException("Price per gram must be positive");
        }
    }

    /**
     * Resolves the target account of a movement: an explicit id must point to
     * an account of the requested metal; without an id the single account of
     * that metal is auto-selected, zero or several candidates are an error.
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
        return candidates.get(0);
    }

    private void ensureActive(PreciousMetalAccount account) {
        if (account.getStatus() != AccountStatus.ACTIVE) {
            throw new InactiveAccountException("Precious metal account '" + account.getName()
                    + "' is " + account.getStatus() + " - movements are only allowed on ACTIVE accounts");
        }
    }

    private void ensureSufficientMetal(PreciousMetalAccount account, BigDecimal weightGrams) {
        if (account.getTotalWeightGrams().compareTo(weightGrams) < 0) {
            throw new IllegalArgumentException("Insufficient metal: total weight is "
                    + account.getTotalWeightGrams().toPlainString() + " g, cannot withdraw "
                    + weightGrams.toPlainString() + " g");
        }
    }

    /**
     * Applies the movement to the account (weight and recorded value) and
     * registers the transaction. ADD credits the value, WITHDRAW debits it.
     */
    private void registerMovement(PreciousMetalAccount account, MetalTransactionType type,
                                  MetalType metalType, BigDecimal weightGrams,
                                  BigDecimal pricePerGram, LocalDate date) {
        BigDecimal totalValue = weightGrams.multiply(pricePerGram).setScale(2, RoundingMode.HALF_EVEN);

        if (type == MetalTransactionType.ADD) {
            account.setTotalWeightGrams(account.getTotalWeightGrams().add(weightGrams));
            account.setBalance(account.getBalance().add(totalValue));
        } else {
            account.setTotalWeightGrams(account.getTotalWeightGrams().subtract(weightGrams));
            account.setBalance(account.getBalance().subtract(totalValue));
        }

        metalTransactionRepository.save(new MetalTransaction(
                account, type, metalType, weightGrams, pricePerGram, totalValue, date));
    }
}
