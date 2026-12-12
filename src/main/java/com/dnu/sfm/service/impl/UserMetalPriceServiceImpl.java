package com.dnu.sfm.service.impl;

import com.dnu.sfm.model.MetalType;
import com.dnu.sfm.model.UserMetalPrice;
import com.dnu.sfm.repository.UserMetalPriceRepository;
import com.dnu.sfm.service.UserMetalPriceService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Default implementation: upsert keyed by (metal, date of entry) and
 * day-granular "latest price" reads for the home screen valuation.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class UserMetalPriceServiceImpl implements UserMetalPriceService {

    /** Stored precision of a user price per gram (matches the DB column). */
    private static final int PRICE_SCALE = 4;

    private final UserMetalPriceRepository userMetalPriceRepository;

    @Override
    @Transactional
    public int savePrices(List<UserMetalPrice> prices) {
        if (prices == null || prices.isEmpty()) {
            return 0;
        }

        int saved = 0;
        for (UserMetalPrice price : prices) {
            if (price == null
                    || price.getMetalType() == null
                    || price.getCurrency() == null
                    || price.getEntryDate() == null
                    || price.getPricePerGram() == null
                    || price.getPricePerGram().signum() <= 0) {
                continue;
            }

            // Natural business key (metal, entry date): the same date is
            // updated in place - price and currency - instead of piling up
            // duplicate rows; any other date appends a new row.
            UserMetalPrice existing = userMetalPriceRepository
                    .findByMetalTypeAndEntryDate(price.getMetalType(), price.getEntryDate())
                    .orElse(null);

            if (existing != null) {
                existing.setPricePerGram(price.getPricePerGram().setScale(PRICE_SCALE, RoundingMode.HALF_UP));
                existing.setCurrency(price.getCurrency());
                existing.setSavedAt(LocalDateTime.now());
                userMetalPriceRepository.save(existing);
                log.info("Updated user price of {} to {} {} per gram dated {}",
                        existing.getMetalType(), existing.getPricePerGram(),
                        existing.getCurrency(), existing.getEntryDate());
            } else {
                userMetalPriceRepository.save(new UserMetalPrice(
                        price.getMetalType(),
                        price.getPricePerGram().setScale(PRICE_SCALE, RoundingMode.HALF_UP),
                        price.getCurrency(),
                        price.getEntryDate()));
                log.info("Saved user price of {} at {} {} per gram dated {}",
                        price.getMetalType(), price.getPricePerGram(),
                        price.getCurrency(), price.getEntryDate());
            }
            saved++;
        }
        return saved;
    }

    @Override
    @Transactional(readOnly = true)
    public List<UserMetalPrice> getLatestPrices() {
        // One latest row per metal, in the fixed MetalType display order
        // (gold first) so the home screen block renders deterministically.
        List<UserMetalPrice> latest = new ArrayList<>();
        for (MetalType metalType : MetalType.values()) {
            findLatestForMetal(metalType).ifPresent(latest::add);
        }
        return latest;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<UserMetalPrice> findLatestForMetal(MetalType metalType) {
        return userMetalPriceRepository.findTopByMetalTypeOrderByEntryDateDescSavedAtDesc(metalType);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<LocalDateTime> findLastSavedAt() {
        return userMetalPriceRepository.findTopByOrderBySavedAtDesc()
                .map(UserMetalPrice::getSavedAt);
    }

    @Override
    @Transactional(readOnly = true)
    public boolean hasAnyPrices() {
        return userMetalPriceRepository.count() > 0;
    }
}
