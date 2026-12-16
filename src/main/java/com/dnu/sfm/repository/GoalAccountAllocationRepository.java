package com.dnu.sfm.repository;

import com.dnu.sfm.model.GoalAccountAllocation;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

/**
 * Persistence access to {@link GoalAccountAllocation} rows - the links
 * between financial goals and the accounts that back them.
 * <p>
 * The lookup by goal is used when loading one goal's shares, the lookup by
 * account when a goal change affects how much of an account is still free to
 * assign. {@link #sumAllocationPercentByAccountId(Long)} is the invariant
 * checker: it returns the total share of one account across all goals, which
 * the service layer must keep at or below 100.0000% before persisting a new
 * or updated allocation.
 */
@Repository
public interface GoalAccountAllocationRepository extends JpaRepository<GoalAccountAllocation, Long> {

    /**
     * All allocations backing one goal - the saved-so-far progress of that
     * goal is computed from these rows.
     */
    List<GoalAccountAllocation> findByGoalId(Long goalId);

    /**
     * All allocations backed by one account - how the account's value is
     * currently split across goals.
     */
    List<GoalAccountAllocation> findByAccountId(Long accountId);

    /**
     * The single allocation linking one goal to one account, if any - the
     * upsert key of the feature: saving a share for a (goal, account) pair
     * again updates that row in place.
     */
    Optional<GoalAccountAllocation> findByGoalIdAndAccountId(Long goalId, Long accountId);

    /**
     * Total percentage share of one account across all goals backing it
     * (e.g., 60.0000 + 40.0000 = 100.0000). An account with no allocations
     * sums to 0. The service layer compares this against 100.0000 before
     * saving, so the combined shares of an account can never overbook its
     * value.
     *
     * @param accountId primary key of the backing account
     * @return sum of the allocation percentages of that account, 0 when none
     */
    @Query("""
            SELECT COALESCE(SUM(a.allocationPercent), 0)
            FROM GoalAccountAllocation a
            WHERE a.account.id = :accountId
            """)
    BigDecimal sumAllocationPercentByAccountId(@Param("accountId") Long accountId);
}
