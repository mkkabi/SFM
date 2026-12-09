package com.dnu.sfm.client;

import com.dnu.sfm.dto.NbuMetalPriceRecordDto;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Client for the NBU exchange site endpoint that publishes daily accounting
 * prices of banking metals:
 * <pre>
 * GET <a href="https://bank.gov.ua/NBU_Exchange/exchange_site?start=yyyymmdd&amp;end=yyyymmdd">...</a>
 *     &amp;valcode=xau&amp;sort=exchangedate&amp;order=desc&amp;json
 * </pre>
 * Per the NBU documentation, a request spanning more than 3 years AND more than
 * one currency is automatically blocked; this client therefore always fetches
 * exactly one metal code per call over a bounded date window.
 */
@Slf4j
@Component
public class NbuMetalPriceClient {

    private static final DateTimeFormatter NBU_REQUEST_DATE = DateTimeFormatter.ofPattern("yyyyMMdd");

    private final RestClient restClient;

    public NbuMetalPriceClient(RestClient.Builder builder) {
        this.restClient = builder
                .baseUrl("https://bank.gov.ua/NBU_Exchange")
                .build();
    }

    /**
     * Fetches daily banking-metal prices for one metal symbol code
     * (XAU, XAG, XPT or XPD) between the given dates (inclusive).
     *
     * @param valCode metal symbol code as used by the NBU API (e.g. "xau")
     * @param start   first requested rate date (inclusive)
     * @param end     last requested rate date (inclusive)
     * @return the parsed records, newest first; empty if the NBU API returned
     *         no data or the call failed
     */
    public List<NbuMetalPriceRecordDto> getMetalPrices(String valCode, LocalDate start, LocalDate end) {
        try {
            log.info("Requesting NBU metal prices for {} between {} and {}...", valCode, start, end);
            List<NbuMetalPriceRecordDto> records = restClient.get()
                    .uri(uriBuilder -> uriBuilder
                            .path("/exchange_site")
                            .queryParam("start", start.format(NBU_REQUEST_DATE))
                            .queryParam("end", end.format(NBU_REQUEST_DATE))
                            .queryParam("valcode", valCode.toLowerCase(Locale.ROOT))
                            .queryParam("sort", "exchangedate")
                            .queryParam("order", "desc")
                            .queryParam("json", "")
                            .build())
                    .retrieve()
                    .body(new ParameterizedTypeReference<List<NbuMetalPriceRecordDto>>() {});

            if (records == null || records.isEmpty()) {
                log.warn("NBU returned 0 metal price records for {} between {} and {}.",
                        valCode, start, end);
                return Collections.emptyList();
            }

            log.info("Successfully fetched {} NBU {} price records between {} and {}.",
                    records.size(), valCode.toUpperCase(Locale.ROOT), start, end);
            return records;

        } catch (Exception ex) {
            log.error("Failed to fetch {} metal prices from NBU: {}", valCode, ex.getMessage());
            return Collections.emptyList();
        }
    }
}
