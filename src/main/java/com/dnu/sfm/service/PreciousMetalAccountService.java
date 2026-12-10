package com.dnu.sfm.service;

import com.dnu.sfm.dto.MetalPurchaseAggregateDto;
import com.dnu.sfm.dto.MetalTransactionDto;
import com.dnu.sfm.dto.PreciousMetalAccountDto;
import com.dnu.sfm.model.AccountStatus;
import com.dnu.sfm.model.MetalTransaction;
import com.dnu.sfm.model.MetalType;
import com.dnu.sfm.model.PreciousMetalAccount;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

public interface PreciousMetalAccountService {

    /**
     * Creates a gold or silver account from the DTO (dispatch on
     * {@link PreciousMetalAccountDto#metalType()}). When the DTO carries an
     * initial weight greater than zero, a purchase price per gram is required
     * and the opening stock is registered as the first metal transaction.
     *
     * @throws IllegalArgumentException if the initial weight has no purchase price
     */
    PreciousMetalAccount createAccount(PreciousMetalAccountDto accountDto);

    /**
     * Fetches a single precious metal account by its identifier.
     *
     * @throws com.dnu.sfm.exception.AccountNotFoundException if no precious metal account exists for the id
     */
    PreciousMetalAccount getAccountById(Long id);

    /**
     * All precious metal accounts (gold and silver).
     */
    List<PreciousMetalAccount> getAllAccounts();

    /**
     * All accounts holding the given metal.
     */
    List<PreciousMetalAccount> getAccountsByMetalType(MetalType metalType);

    /**
     * Adds metal (in grams) to a precious metal account and registers the
     * movement (weight, price per gram, date, metal type) as a
     * {@link MetalTransaction} of type ADD.
     * <p>
     * When {@code accountId} is null, the account is chosen automatically if
     * the user owns exactly one account of the given metal; with zero or
     * several candidates an error is thrown.
     *
     * @param accountId   id of the target account, or null for auto-selection
     * @param metalType   metal being added (GOLD or SILVER)
     * @param weightGrams weight added, must be positive
     * @param pricePerGram price per gram in the account currency, must be positive
     * @param date        the date the metal was physically added (may be backdated)
     * @return the updated account
     * @throws com.dnu.sfm.exception.AccountNotFoundException if an explicit id is unknown
     * @throws IllegalArgumentException if no/single/multiple account resolution fails,
     *                                  the weight or price is not positive, or the date is missing
     * @throws com.dnu.sfm.exception.InactiveAccountException if the account is not ACTIVE
     */
    PreciousMetalAccount addMetal(Long accountId, MetalType metalType,
                                  BigDecimal weightGrams, BigDecimal pricePerGram, LocalDate date);

    /**
     * Withdraws metal (in grams) from a precious metal account and registers
     * the movement as a {@link MetalTransaction} of type WITHDRAW. Account
     * resolution works exactly as in {@link #addMetal}.
     *
     * @throws IllegalArgumentException if the weight exceeds the holding
     * @throws com.dnu.sfm.exception.InactiveAccountException if the account is not ACTIVE
     */
    PreciousMetalAccount withdrawMetal(Long accountId, MetalType metalType,
                                       BigDecimal weightGrams, BigDecimal pricePerGram, LocalDate date);

    /**
     * Changes the status of the precious metal account (e.g. ACTIVE, FROZEN, CLOSED).
     */
    PreciousMetalAccount changeAccountStatus(Long id, AccountStatus newStatus);

    /**
     * Full metal movement history of one account, newest first.
     */
    List<MetalTransactionDto> getMetalTransactions(Long accountId);

    /**
     * Aggregates every ADD movement over all precious metal accounts per metal
     * type and account currency: the total purchased weight (grams are
     * currency-independent) and the total recorded purchase value in that
     * currency. Feeds the average-cost basis of the home screen metal
     * performance block; withdrawals are deliberately excluded, so prices
     * recorded at withdrawal time can never distort the average purchase cost.
     *
     * @return one aggregate row per (metal type, account currency) pair that
     *         has at least one ADD movement, empty when nothing was purchased
     */
    List<MetalPurchaseAggregateDto> aggregatePurchasesByMetalAndCurrency();

}
