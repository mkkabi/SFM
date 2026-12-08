package com.dnu.sfm.repository;

import com.dnu.sfm.model.NbuMetalPrice;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

@Repository
public interface NbuMetalPriceRepository extends JpaRepository<NbuMetalPrice, Long> {

    /** Newest stored price of one metal, e.g. the "current" gold price. */
    Optional<NbuMetalPrice> findTopByValCodeOrderByPriceDateDesc(String valCode);

    /** All metals stored for one rate date. */
    List<NbuMetalPrice> findByPriceDate(LocalDate priceDate);

    /** All metals stored within the given rate date window (inclusive), for bulk upserts. */
    List<NbuMetalPrice> findByPriceDateBetween(LocalDate start, LocalDate end);

    /** The newest stored row over all metals; exposes the latest ingested rate date. */
    Optional<NbuMetalPrice> findTopByOrderByPriceDateDesc();
}
