package com.dnu.sfm.repository;

import com.dnu.sfm.model.NbuExchangeRate;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

@Repository
public interface NbuExchangeRateRepository extends JpaRepository<NbuExchangeRate, Long> {

    /** All currencies stored for one rate date. */
    List<NbuExchangeRate> findByRateDate(LocalDate rateDate);

    /** All currencies stored within the given rate date window (inclusive), for bulk upserts. */
    List<NbuExchangeRate> findByRateDateBetween(LocalDate start, LocalDate end);

    /** Newest stored rate of one currency at or before the given date (offline fallback). */
    Optional<NbuExchangeRate> findTopByValCodeAndRateDateLessThanEqualOrderByRateDateDesc(
            String valCode, LocalDate date);

    /** Newest stored row over all currencies at or before the given date; exposes the latest ingested rate date. */
    Optional<NbuExchangeRate> findTopByRateDateLessThanEqualOrderByRateDateDesc(LocalDate date);
}
