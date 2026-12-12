package com.dnu.sfm.repository;

import com.dnu.sfm.model.MetalType;
import com.dnu.sfm.model.UserMetalPrice;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.Optional;

@Repository
public interface UserMetalPriceRepository extends JpaRepository<UserMetalPrice, Long> {

    /** One stored row per (metal, entry date) - the upsert key of the feature. */
    Optional<UserMetalPrice> findByMetalTypeAndEntryDate(MetalType metalType, LocalDate entryDate);

    /**
     * The latest stored price of one metal: newest entry date first, the most
     * recently saved row wins when several share an entry date.
     */
    Optional<UserMetalPrice> findTopByMetalTypeOrderByEntryDateDescSavedAtDesc(MetalType metalType);

    /** The row saved last over all metals - the "prices last saved" indicator. */
    Optional<UserMetalPrice> findTopByOrderBySavedAtDesc();
}
