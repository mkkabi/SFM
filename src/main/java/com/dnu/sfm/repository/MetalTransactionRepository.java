package com.dnu.sfm.repository;

import com.dnu.sfm.dto.MetalPurchaseAggregateDto;
import com.dnu.sfm.model.MetalTransaction;
import com.dnu.sfm.model.MetalTransactionType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface MetalTransactionRepository extends JpaRepository<MetalTransaction, Long> {

    /**
     * All metal movements of one account, newest first
     * (id as tie-breaker when two movements share the same date).
     */
    List<MetalTransaction> findByAccountIdOrderByDateDescIdDesc(Long accountId);

    /**
     * All metal movements of one account, oldest first - the chronological
     * order the per-account metal holdings chart replays.
     */
    List<MetalTransaction> findByAccountIdOrderByDateAscIdAsc(Long accountId);

    /**
     * Aggregates every movement of the given type over all precious metal
     * accounts per metal type and account currency: the total moved weight
     * (grams are currency-independent) and the total recorded value in that
     * currency. Called with {@link MetalTransactionType#ADD} it produces the
     * purchase aggregates the average-cost basis of the home screen metal
     * performance block is computed from; the account currency grouping keeps
     * values recorded in different currencies from being summed up blindly.
     */
    @Query("""
            SELECT new com.dnu.sfm.dto.MetalPurchaseAggregateDto(
                        t.metalType,
                        t.account.currency,
                        SUM(t.weightGrams),
                        SUM(t.totalValue))
            FROM MetalTransaction t
            WHERE t.type = :type
            GROUP BY t.metalType, t.account.currency
            """)
    List<MetalPurchaseAggregateDto> aggregateMovementsByMetalAndCurrency(
            @Param("type") MetalTransactionType type);

}
