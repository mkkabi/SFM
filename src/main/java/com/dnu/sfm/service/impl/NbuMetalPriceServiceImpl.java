package com.dnu.sfm.service.impl;

import com.dnu.sfm.client.NbuMetalPriceClient;
import com.dnu.sfm.dto.NbuMetalPriceRecordDto;
import com.dnu.sfm.model.NbuBankingMetal;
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
 * NBU publishes one price series per banking metal, so a fetch is one remote
 * call per metal code; persistence is a single transactional bulk upsert keyed
 * by (price date, val code) instead of a per-row find/save loop, mirroring the
 * NBU monthly inflation ingestion.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class NbuMetalPriceServiceImpl implements NbuMetalPriceService {

    /** Days requested on the very first sync, when the database is still empty. */
    private static final int INITIAL_WINDOW_DAYS = 14;

    /** One day of overlap with the stored history so late calcdate revisions are picked up. */
    private static final int REVISION_OVERLAP_DAYS = 1;

    private final NbuMetalPriceRepository metalPriceRepository;
    private final NbuMetalPriceClient nbuMetalPriceClient;

    @Override
    public List<NbuMetalPrice> fetchFromNbu(LocalDate startDate, LocalDate endDate) {
        log.info("Requesting NBU metal prices for all banking metals between {} and {}", startDate, endDate);

        List<NbuMetalPrice> entities = new ArrayList<>();
        for (NbuBankingMetal metal : NbuBankingMetal.values()) {
            // One metal code per call: stays inside the NBU restriction that
            // blocks periods over 3 years combined with multiple currencies.
            List<NbuMetalPrice> metalPrices = nbuMetalPriceClient
                    .getMetalPrices(metal.getValCode(), startDate, endDate)
                    .stream()
                    .filter(dto -> dto.isValid())
                    .map(NbuMetalPrice::fromDto)
                    .toList();

            if (metalPrices.isEmpty()) {
                log.warn("NBU returned no {} prices between {} and {} - continuing with the other metals.",
                        metal.getValCode(), startDate, endDate);
            }
            entities.addAll(metalPrices);
        }

        log.info("Fetched {} NBU metal price records between {} and {}", entities.size(), startDate, endDate);
        return entities;
    }

    @Override
    @Transactional
    public int upsertRecords(List<NbuMetalPrice> entities) {
        if (entities == null || entities.isEmpty()) {
            return 0;
        }

        LocalDate windowStart = entities.stream().map(NbuMetalPrice::getPriceDate).min(LocalDate::compareTo)
                .orElseThrow();
        LocalDate windowEnd = entities.stream().map(NbuMetalPrice::getPriceDate).max(LocalDate::compareTo)
                .orElseThrow();

        // One bulk load of the affected window instead of a SELECT per row; last
        // occurrence wins on the (theoretically impossible) duplicate business
        // keys already in the DB.
        Map<String, NbuMetalPrice> byBusinessKey = new HashMap<>();
        for (NbuMetalPrice existing : metalPriceRepository.findByPriceDateBetween(windowStart, windowEnd)) {
            byBusinessKey.put(businessKey(existing), existing);
        }

        for (NbuMetalPrice incoming : entities) {
            NbuMetalPrice existing = byBusinessKey.get(businessKey(incoming));
            if (existing != null) {
                existing.setNumericCode(incoming.getNumericCode());
                existing.setNameUa(incoming.getNameUa());
                existing.setNameEn(incoming.getNameEn());
                existing.setRatePerUnit(incoming.getRatePerUnit());
                existing.setUnits(incoming.getUnits());
                existing.setCalcDate(incoming.getCalcDate());
            } else {
                byBusinessKey.put(businessKey(incoming), incoming);
            }
        }

        metalPriceRepository.saveAll(new ArrayList<>(byBusinessKey.values()));

        log.info("Upserted {} NBU metal price records between {} and {} ({} total stored in window)",
                entities.size(), windowStart, windowEnd, byBusinessKey.size());
        return entities.size();
    }

    @Override
    @Transactional(readOnly = true)
    public List<NbuMetalPrice> getLatestPrices() {
        return metalPriceRepository.findTopByOrderByPriceDateDesc()
                .map(NbuMetalPrice::getPriceDate)
                .map(metalPriceRepository::findByPriceDate)
                .orElseGet(() -> latestPerMetalByLookup());
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<LocalDate> findLatestPriceDate() {
        return metalPriceRepository.findTopByOrderByPriceDateDesc()
                .map(NbuMetalPrice::getPriceDate);
    }

    @Override
    public int refreshCurrentPrices(LocalDate today) {
        Optional<LocalDate> latestStored = findLatestPriceDate();
        if (latestStored.isPresent() && !latestStored.get().isBefore(today)) {
            log.debug("NBU metal prices already current as of {}; skipping refresh", latestStored.get());
            return 0;
        }

        LocalDate start = latestStored
                .map(date -> date.minusDays(REVISION_OVERLAP_DAYS))
                .orElse(today.minusDays(INITIAL_WINDOW_DAYS));

        List<NbuMetalPrice> entities = fetchFromNbu(start, today);
        return upsertRecords(entities);
    }

    /**
     * Fallback for ragged histories where metals stopped being published on
     * different dates: falls back to the newest row of each metal individually.
     */
    private List<NbuMetalPrice> latestPerMetalByLookup() {
        List<NbuMetalPrice> latestPerMetal = new ArrayList<>();
        for (NbuBankingMetal metal : NbuBankingMetal.values()) {
            metalPriceRepository.findTopByValCodeOrderByPriceDateDesc(metal.getValCode())
                    .ifPresent(latestPerMetal::add);
        }
        return latestPerMetal;
    }

    private static String businessKey(NbuMetalPrice entity) {
        return entity.getPriceDate() + "|" + entity.getValCode();
    }
}
