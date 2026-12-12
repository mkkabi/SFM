package com.dnu.sfm.service;

import com.dnu.sfm.model.MetalType;
import com.dnu.sfm.model.UserMetalPrice;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/**
 * Business logic for the user-entered metal prices feature ("Settings &rarr;
 * Set Metal Prices"): persists the prices the user types in for the metals of
 * {@link MetalType} together with their date of entry and currency, and serves
 * the latest saved price of every metal for the "Metal Performance (Your
 * Prices)" block of the home screen.
 */
public interface UserMetalPriceService {

    /**
     * Persists one price per metal as a single atomic transaction. Rows that
     * already exist for the same (metal, entry date) are updated in place -
     * including the currency - the rest are inserted. Entries without a price
     * are skipped, so the user can update only some of the metals at once.
     *
     * @param prices the prices to store (metal, price per gram, currency,
     *               date of entry)
     * @return the number of prices actually persisted
     */
    int savePrices(List<UserMetalPrice> prices);

    /**
     * The latest saved price of every metal that has one (gold first): the
     * row with the newest date of entry, the most recently saved one winning
     * a tie. Feeds the "Metal Performance (Your Prices)" block.
     */
    List<UserMetalPrice> getLatestPrices();

    /**
     * The latest saved price of one metal, or empty when the user never
     * entered a price for it.
     */
    Optional<UserMetalPrice> findLatestForMetal(MetalType metalType);

    /**
     * When the prices were last saved over all metals - the date shown next
     * to the "Metal Performance (Your Prices)" heading.
     */
    Optional<LocalDateTime> findLastSavedAt();

    /**
     * Whether the user has entered any metal price at all - drives the
     * "enter your prices" prompt of the home screen block.
     */
    boolean hasAnyPrices();
}
