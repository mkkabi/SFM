package com.dnu.sfm.dto;

import com.dnu.sfm.model.NbuMetalPrice;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Locks in the NBU exchange-site metal price conventions: the per-unit price
 * comes from rate_per_unit when present, falls back to rate/units for legacy
 * payloads (units=10), dates use dd.MM.yyyy, and the calculation date may be
 * empty in old responses.
 * <p>
 * Reference points: 03.06.2019 gold rate_per_unit 34803.685 UAH/oz
 * (LBMA fix $1326.35 x 26.2334 UAH/USD), 03.06.2022 gold 54290.95 UAH/oz.
 */
class NbuMetalPriceRecordDtoTest {

    private final ObjectMapper objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());

    private static final String MODERN_JSON = """
            [{"exchangedate":"06.12.2026","r030":959,"cc":"XAU","txt":"Золото",
              "enname":"Gold","rate":168092.68,"units":1,"rate_per_unit":168092.68,
              "group":"3","calcdate":"03.12.2026","special":null}]
            """;

    /** Legacy payload shape: units=10 and no explicit per-unit price, empty calcdate, no enname. */
    private static final String LEGACY_JSON = """
            [{"exchangedate":"03.06.2019","r030":959,"cc":"XAU","txt":"Золото",
              "enname":null,"rate":348036.85,"units":10,"group":"3","calcdate":"","special":null}]
            """;

    @Test
    @DisplayName("Modern payload (units=1) parses rate_per_unit directly")
    void modernPayloadParses() throws Exception {
        NbuMetalPriceRecordDto dto = objectMapper.readValue(MODERN_JSON, NbuMetalPriceRecordDto[].class)[0];

        assertThat(dto.valCode()).isEqualTo("XAU");
        assertThat(dto.exchangeDate()).isEqualTo(LocalDate.of(2026, 12, 6));
        assertThat(dto.numericCode()).isEqualTo(959);
        assertThat(dto.effectiveRatePerUnit()).isEqualByComparingTo("168092.68");
        assertThat(dto.toCalcDate()).isEqualTo(LocalDate.of(2026, 12, 3));
        assertThat(dto.isValid()).isTrue();
    }

    @Test
    @DisplayName("Legacy payload (units=10, no rate_per_unit) falls back to rate/units")
    void legacyPayloadDividesRateByUnits() throws Exception {
        NbuMetalPriceRecordDto dto = objectMapper.readValue(LEGACY_JSON, NbuMetalPriceRecordDto[].class)[0];

        assertThat(dto.effectiveRatePerUnit()).isEqualByComparingTo("34803.685");
        assertThat(dto.toCalcDate()).isNull();
        assertThat(dto.isValid()).isTrue();
    }

    @Test
    @DisplayName("Null units are treated as 1 in the legacy fallback")
    void nullUnitsTreatedAsOne() {
        NbuMetalPriceRecordDto dto = new NbuMetalPriceRecordDto(
                LocalDate.of(2026, 12, 6), 959, "XAU", "Золото", "Gold",
                new BigDecimal("100.00"), null, null, "3", null, null);

        assertThat(dto.effectiveRatePerUnit()).isEqualByComparingTo("100.00");
    }

    @Test
    @DisplayName("Records without a date, valcode or positive price are not ingestable")
    void invalidRecordsAreRejected() {
        NbuMetalPriceRecordDto noDate = new NbuMetalPriceRecordDto(
                null, 959, "XAU", "Золото", "Gold", new BigDecimal("100"), 1,
                new BigDecimal("100"), "3", null, null);
        NbuMetalPriceRecordDto noCode = new NbuMetalPriceRecordDto(
                LocalDate.of(2026, 12, 6), 959, " ", "Золото", "Gold", new BigDecimal("100"), 1,
                new BigDecimal("100"), "3", null, null);
        NbuMetalPriceRecordDto zeroRate = new NbuMetalPriceRecordDto(
                LocalDate.of(2026, 12, 6), 959, "XAU", "Золото", "Gold", BigDecimal.ZERO, 1,
                BigDecimal.ZERO, "3", null, null);

        assertThat(noDate.isValid()).isFalse();
        assertThat(noCode.isValid()).isFalse();
        assertThat(zeroRate.isValid()).isFalse();
    }

    @Test
    @DisplayName("Entity factory stores the per-ounce price and derives the per-gram price")
    void entityFactoryMapsFields() {
        NbuMetalPriceRecordDto dto = new NbuMetalPriceRecordDto(
                LocalDate.of(2026, 12, 6), 959, "xau", "Золото", "Gold",
                new BigDecimal("168092.68"), 1, new BigDecimal("168092.68"),
                "3", "03.12.2026", null);

        NbuMetalPrice entity = NbuMetalPrice.fromDto(dto);

        assertThat(entity.getPriceDate()).isEqualTo(LocalDate.of(2026, 12, 6));
        assertThat(entity.getValCode()).isEqualTo("XAU");
        assertThat(entity.getNumericCode()).isEqualTo(959);
        assertThat(entity.getRatePerUnit()).isEqualByComparingTo("168092.6800");
        assertThat(entity.getCalcDate()).isEqualTo(LocalDate.of(2026, 12, 3));
        // 168092.68 / 31.1034768 grams per troy ounce = 5404.3052
        assertThat(entity.getRatePerGram()).isEqualByComparingTo("5404.3052");
    }

    @Test
    @DisplayName("Entity factory fails loudly on bad data instead of persisting it")
    void entityFactoryRejectsBadData() {
        NbuMetalPriceRecordDto missingValcode = new NbuMetalPriceRecordDto(
                LocalDate.of(2026, 12, 6), 959, null, "Золото", "Gold",
                new BigDecimal("100"), 1, new BigDecimal("100"), "3", null, null);
        NbuMetalPriceRecordDto missingPrice = new NbuMetalPriceRecordDto(
                LocalDate.of(2026, 12, 6), 959, "XAU", "Золото", "Gold",
                null, 1, null, "3", null, null);

        assertThatThrownBy(() -> NbuMetalPrice.fromDto(missingValcode))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> NbuMetalPrice.fromDto(missingPrice))
                .isInstanceOf(IllegalStateException.class);
    }
}
