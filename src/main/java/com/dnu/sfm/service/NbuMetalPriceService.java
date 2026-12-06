package com.dnu.sfm.service;

import com.dnu.sfm.model.NbuMetalPrice;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/**
 * Business logic for the NBU banking-metal price feature: fetching daily
 * accounting prices from the NBU exchange site, persisting them transactionally
 * (exactly like the NBU inflation records), and exposing the latest stored
 * price of every metal for the home page widget.
 */
public interface NbuMetalPriceService {

    /**
     * Fetches metal prices for all NBU banking metals (XAU, XAG, XPT, XPD)
     * between the given dates and converts them to entities. One remote call is
     * made per metal, which keeps every request within the documented NBU
     * restriction (max one currency per multi-year period). Performs no
     * database access.
     *
     * @return the fetched entities; empty if the NBU API returned no data
     * @throws IllegalStateException if a fetched record cannot be converted
     */
    List<NbuMetalPrice> fetchFromNbu(LocalDate startDate, LocalDate endDate);

    /**
     * Persists the given entities as one atomic transaction: rows that already
     * exist for the same date and metal are updated in place, the rest are
     * inserted.
     *
     * @return the number of processed input records
     */
    int upsertRecords(List<NbuMetalPrice> entities);

    /**
     * The latest stored price of every banking metal, gold first, for the home
     * page widget.
     */
    List<NbuMetalPrice> getLatestPrices();

    /**
     * The newest rate date stored over all metals.
     */
    Optional<LocalDate> findLatestPriceDate();

    /**
     * Keeps the stored prices current for the home page: when nothing is stored
     * yet, or the newest stored rate date is older than {@code today}, the
     * missing window is fetched from the NBU API and upserted. Idempotent - a
     * database that already holds today's prices is not re-fetched.
     *
     * @param today the current date
     * @return the number of records ingested by the refresh, 0 when already current
     */
    int refreshCurrentPrices(LocalDate today);
}
