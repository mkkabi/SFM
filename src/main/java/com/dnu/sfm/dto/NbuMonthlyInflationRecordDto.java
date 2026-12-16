package com.dnu.sfm.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.math.BigDecimal;
import java.time.YearMonth;

/**
 * Data Transfer Object representing a monthly inflation record returned by the NBU StatService API.
 * Target endpoint: <a href="https://bank.gov.ua/NBUStatService/v1/statdirectory/inflation?period=m&date=YYYYMM&json">...</a>
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record NbuMonthlyInflationRecordDto(
        @JsonProperty("dt")
        String dt,

        @JsonProperty("txt")
        String txt,

        @JsonProperty("txten")
        String txten,

        @JsonProperty("id_api")
        String idApi,

        @JsonProperty("leveli")
        String leveli,

        @JsonProperty("parent")
        String parent,

        @JsonProperty("freq")
        String freq,

        //Потребительская корзина инфляции
        @JsonProperty("mcrd081")
        String commodityGroup,

        @JsonProperty("ku")
        String regionCode,

        //Отрасли для промышленной инфляции PPI
        @JsonProperty("mcrk110")
        String mcrk110,

        //Тип зрізу показника - PCPM_, DTPY_ ...
        @JsonProperty("tzep")
        String indexType,

        @JsonProperty("value")
        BigDecimal value
) {


    /**
     * Parses NBU date formats ("20230101", "202301", "01.01.2023", or "2023-01-01") into {@link YearMonth}.
     */
    public YearMonth toYearMonth() {
        if (dt == null || dt.isBlank()) {
            return null;
        }
        String clean = dt.trim();

        if (clean.matches("\\d{6,8}")) {
            return YearMonth.of(
                    Integer.parseInt(clean.substring(0, 4)),
                    Integer.parseInt(clean.substring(4, 6))
            );
        }

        if (clean.contains(".")) {
            String[] parts = clean.split("\\.");
            if (parts.length == 3) {
                return YearMonth.of(Integer.parseInt(parts[2]), Integer.parseInt(parts[1]));
            }
        }

        if (clean.contains("-")) {
            String[] parts = clean.split("-");
            if (parts.length >= 2) {
                return YearMonth.of(Integer.parseInt(parts[0]), Integer.parseInt(parts[1]));
            }
        }

        return null;
    }

    /**
     * Returns the monthly growth percentage rate directly (e.g. 0.7 for +0.7%).
     */
    public BigDecimal toRatePercent() {
        return value != null ? value : BigDecimal.ZERO;
    }

}