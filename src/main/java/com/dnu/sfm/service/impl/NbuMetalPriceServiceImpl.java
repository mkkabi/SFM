package com.dnu.sfm.service.impl;

import com.dnu.sfm.client.NbuMetalPriceClient;
import com.dnu.sfm.dto.NbuMetalPriceRecordDto;
import com.dnu.sfm.model.NbuMetalPrice;
import com.dnu.sfm.repository.NbuMetalPriceRepository;
import com.dnu.sfm.service.NbuMetalPriceService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Default implementation of the NBU banking-metal price ingestion: one remote
 * call per metal over a bounded date window, transactional bulk upsert keyed
 * by (price date, val code), and day-granular staleness logic for the home
 * page refresh.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class NbuMetalPriceServiceImpl implements NbuMetalPriceService {

    /** NBU banking metal symbol codes in display order (gold first). */
    private static final List<String> BANKING_METALS = List.of("XAU", "XAG", "XPT", "XPD");

    /** Days fetched on the very first run when nothing is stored yet. */
    private static final int INITIAL_WINDOW_DAYS = 14;

    private final NbuMetalPriceRepository metalPriceRepository;
    private final NbuMetalPriceClient nbuMetalPriceClient;

    @Override
    public List<NbuMetalPrice> fetchFromNbu(LocalDate startDate, LocalDate endDate) {
        List<NbuMetalPrice> entities = new ArrayList<>();

        // One remote call per metal keeps every request inside the documented
        // NBU restriction (max one currency per multi-year period).
        for (String valCode : BANKING_METALS) {
            List<NbuMetalPriceRecordDto> records =
                    nbuMetalPriceClient.getMetalPrices(valCode, startDate, endDate);
            for (NbuMetalPriceRecordDto dto : records) {
                try {
                    entities.add(NbuMetalPrice.fromDto(dto));
                } catch (IllegalStateException ex) {
                    // Invalid rows (missing date/valcode, non-positive price)
                    // are dropped instead of failing the whole window.
                    log.warn("Skipping invalid NBU metal price record for {} dated {}: {}",
                            valCode, dto.exchangeDate(), ex.getMessage());
                }
            }
        }

        log.info("Fetched {} valid NBU metal price record(s) between {} and {}",
                entities.size(), startDate, endDate);
        return entities;
    }

    @Override
    @Transactional
    public int upsertRecords(List<NbuMetalPrice> entities) {
        if (entities == null || entities.isEmpty()) {
            return 0;
        }

        // One bulk load covering the incoming window instead of a SELECT per
        // row; the map is keyed by the natural business key (date, valcode).
        LocalDate minDate = null;
        LocalDate maxDate = null;
        for (NbuMetalPrice entity : entities) {
            if (entity.getPriceDate() == null || entity.getValCode() == null) {
                continue;
            }
            if (minDate == null || entity.getPriceDate().isBefore(minDate)) {
                minDate = entity.getPriceDate();
            }
            if (maxDate == null || entity.getPriceDate().isAfter(maxDate)) {
                maxDate = entity.getPriceDate();
            }
        }
        if (minDate == null) {
            return 0;
        }

        Map<String, NbuMetalPrice> existingByKey = new HashMap<>();
        for (NbuMetalPrice stored : metalPriceRepository.findByPriceDateBetween(minDate, maxDate)) {
            existingByKey.put(businessKey(stored), stored);
        }

        List<NbuMetalPrice> toSave = new ArrayList<>();
        for (NbuMetalPrice incoming : entities) {
            String key = businessKey(incoming);
            if (key == null) {
                continue;
            }
            NbuMetalPrice existing = existingByKey.get(key);
            if (existing != null) {
                // Same (date, valcode) row: update in place, keep the identity.
                applyIncomingValues(existing, incoming);
                toSave.add(existing);
            } else {
                toSave.add(incoming);
            }
        }

        metalPriceRepository.saveAll(toSave);
        log.info("Upserted {} NBU metal price record(s) ({} inserted, {} updated) between {} and {}",
                entities.size(), toSave.size() - (entities.size() - toSave.size()),
                entities.size() - toSave.size(), minDate, maxDate);
        return entities.size();
    }

    @Override
    @Transactional(readOnly = true)
    public List<NbuMetalPrice> getLatestPrices() {
        Optional<NbuMetalPrice> newest = metalPriceRepository.findTopByOrderByPriceDateDesc();
        if (newest.isPresent()) {
            List<NbuMetalPrice> rows = metalPriceRepository.findByPriceDate(newest.get().getPriceDate());
            if (!rows.isEmpty()) {
                return sortByMetalOrder(rows);
            }
        }

        // Ragged history (a metal missing on the newest date): fall back to the
        // newest stored row of every metal, in the fixed display order.
        List<NbuMetalPrice> latest = new ArrayList<>();
        for (String valCode : BANKING_METALS) {
            metalPriceRepository.findTopByValCodeOrderByPriceDateDesc(valCode).ifPresent(latest::add);
        }
        return latest;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<LocalDate> findLatestPriceDate() {
        return metalPriceRepository.findTopByOrderByPriceDateDesc()
                .map(NbuMetalPrice::getPriceDate);
    }

    @Override
    @Transactional
    public int refreshCurrentPrices(LocalDate today) {
        Optional<NbuMetalPrice> newest = metalPriceRepository.findTopByOrderByPriceDateDesc();
        if (newest.isPresent() && !newest.get().getPriceDate().isBefore(today)) {
            // The stored history already covers today - nothing to fetch.
            return 0;
        }

        LocalDate start = newest
                .map(price -> price.getPriceDate().minusDays(1)) // one day overlap: late revisions are picked up
                .orElse(today.minusDays(INITIAL_WINDOW_DAYS));

        List<NbuMetalPrice> fetched = fetchFromNbu(start, today);
        if (fetched.isEmpty()) {
            return 0;
        }
        return upsertRecords(fetched);
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    /** Natural business key of a stored price row: price date + val code. */
    private static String businessKey(NbuMetalPrice entity) {
        if (entity.getPriceDate() == null || entity.getValCode() == null) {
            return null;
        }
        return entity.getPriceDate() + "|" + entity.getValCode().trim().toUpperCase();
    }

    /** Copies the mutable payload of an incoming row onto the stored row. */
    private static void applyIncomingValues(NbuMetalPrice target, NbuMetalPrice source) {
        target.setRatePerUnit(source.getRatePerUnit());
        target.setUnits(source.getUnits());
        target.setCalcDate(source.getCalcDate());
        if (source.getNumericCode() != null) {
            target.setNumericCode(source.getNumericCode());
        }
        if (source.getNameUa() != null) {
            target.setNameUa(source.getNameUa());
        }
        if (source.getNameEn() != null) {
            target.setNameEn(source.getNameEn());
        }
    }

    /** Orders rows by the fixed banking-metal display order (gold first). */
    private static List<NbuMetalPrice> sortByMetalOrder(List<NbuMetalPrice> rows) {
        List<NbuMetalPrice> sorted = new ArrayList<>(rows);
        sorted.sort(java.util.Comparator.comparingInt(
                row -> BANKING_METALS.indexOf(row.getValCode())));
        return sorted;
    }
}
