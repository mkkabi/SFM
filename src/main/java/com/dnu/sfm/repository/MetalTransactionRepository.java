package com.dnu.sfm.repository;

import com.dnu.sfm.model.MetalTransaction;
import org.springframework.data.jpa.repository.JpaRepository;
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

}
