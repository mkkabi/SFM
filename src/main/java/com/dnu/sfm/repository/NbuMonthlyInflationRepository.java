package com.dnu.sfm.repository;

import com.dnu.sfm.model.NbuMonthlyInflation;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.List;

@Repository
public interface NbuMonthlyInflationRepository extends JpaRepository<NbuMonthlyInflation, Long> {
    /** All records (national + every regional breakdown) stored for one month. */
    List<NbuMonthlyInflation> findByRecordDate(LocalDate recordDate);

    /** Total number of stored records (all scopes) for one month. */
    long countByRecordDate(LocalDate recordDate);
}