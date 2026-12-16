package com.dnu.sfm.controller;


import com.dnu.sfm.config.DataInitializer;
import com.dnu.sfm.dto.BalanceHistoryDto;
import com.dnu.sfm.dto.InflationEstimateDto;
import com.dnu.sfm.dto.PortfolioSummaryDto;
import com.dnu.sfm.exception.AccountNotFoundException;
import com.dnu.sfm.model.Currency;
import com.dnu.sfm.model.ExchangeRate;
import com.dnu.sfm.model.NbuMetalPrice;
import com.dnu.sfm.repository.AccountRepository;
import com.dnu.sfm.service.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;

import java.time.LocalDate;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

@Slf4j
@Controller
@RequiredArgsConstructor
public class HomeController {

    private static final Set<String> FEATURED_CURRENCIES = Set.of("USD", "EUR", "PLN", "GBP");

    private final ExchangeRateProviderService exchangeRateProviderService;
    private final NbuMetalPriceService nbuMetalPriceService;
    private final PortfolioValuationService portfolioValuationService;
    private final InflationEstimateService inflationEstimateService;
    private final BalanceHistoryService balanceHistoryService;
    private final UserMetalPriceService userMetalPriceService;
    private final MarketCurrencyExchangeService marketCurrencyExchangeService;
    private final ObjectMapper objectMapper;

    private final AccountRepository accountRepository;
    private final CashAccountService cashAccountService;
    private final DepositAccountService depositAccountService;
    private final PreciousMetalAccountService preciousMetalAccountService;
    private final TransactionService transactionService;
    private final TransferService transferService;

    @GetMapping({"/", "home"})
    public String home(Model model) {
        LocalDate today = LocalDate.now();
        LocalDate ratesDate = today;
        List<ExchangeRate> todayRates = Collections.emptyList();

        try {
            // Persistence-first: stored rates are served from the database; the
            // NBU API is only hit when nothing usable is persisted, and the
            // fetched sheet is stored for later reads.
            List<ExchangeRate> allRates = exchangeRateProviderService.getFullRateSheetForDate(today);
            if (!allRates.isEmpty()) {
                todayRates = allRates.stream()
                        .filter(rate -> FEATURED_CURRENCIES.contains(rate.getCurrencyCode()))
                        .toList();

                LocalDate effectiveDate = allRates.getFirst().getExchangeDate();
                if (effectiveDate != null) {
                    ratesDate = effectiveDate;
                }
            }
        } catch (Exception ex) {
            log.warn("Failed to load current NBU exchange rates: {}", ex.getMessage());
        }

        model.addAttribute("ratesDate", ratesDate);
        model.addAttribute("exchangeRates", todayRates);

        // NBU banking-metal accounting prices: keep the stored history current
        // (idempotent, one fetch window per day at most), then serve the latest
        // stored rows so the widget never depends on the remote API being up.
        try {
            nbuMetalPriceService.refreshCurrentPrices(today);
        } catch (Exception ex) {
            log.warn("Failed to refresh NBU metal prices: {}", ex.getMessage());
        }
        try {
            List<NbuMetalPrice> metalPrices = nbuMetalPriceService.getLatestPrices();
            model.addAttribute("metalPrices", metalPrices);
            model.addAttribute("metalPricesDate", nbuMetalPriceService.findLatestPriceDate().orElse(null));
        } catch (Exception ex) {
            log.warn("Failed to load NBU metal prices: {}", ex.getMessage());
            model.addAttribute("metalPrices", Collections.emptyList());
        }

        // Total weight per metal type across all precious metal accounts,
        // valued at the latest NBU accounting price, for the
        // "Balances by Currency" section of the home screen.
        try {
            model.addAttribute("metalHoldings", portfolioValuationService.getMetalHoldings());
        } catch (Exception ex) {
            log.warn("Failed to compute metal holdings: {}", ex.getMessage());
            model.addAttribute("metalHoldings", Collections.emptyList());
        }

        // Average purchase price per gram and unrealized gain/loss (UAH and %)
        // per metal type - current NBU value vs average-cost basis - for the
        // "Metal Performance" block of the home screen.
        try {
            model.addAttribute("metalPerformance", portfolioValuationService.getMetalPerformance());
        } catch (Exception ex) {
            log.warn("Failed to compute metal performance: {}", ex.getMessage());
            model.addAttribute("metalPerformance", Collections.emptyList());
        }

        // The same calculations driven by the prices the user entered in
        // "Settings -> Set Metal Prices": the holding is valued at the latest
        // saved user price per gram and the unrealized gain/loss is reported
        // in the currency that price was provided in. "userPricesConfigured"
        // switches the block to its "please enter your prices" prompt, and
        // "userPricesSavedAt" is the date the prices were last saved.
        boolean userPricesConfigured = false;
        try {
            model.addAttribute("userMetalPerformance",
                    portfolioValuationService.getMetalPerformanceWithUserPrices());
            userPricesConfigured = userMetalPriceService.hasAnyPrices();
        } catch (Exception ex) {
            log.warn("Failed to compute user-price metal performance: {}", ex.getMessage());
            model.addAttribute("userMetalPerformance", Collections.emptyList());
        }
        model.addAttribute("userPricesConfigured", userPricesConfigured);
        try {
            model.addAttribute("userPricesSavedAt", userMetalPriceService.findLastSavedAt().orElse(null));
        } catch (Exception ex) {
            log.warn("Failed to load the user prices save date: {}", ex.getMessage());
        }

        // Portfolio composition (cash / deposits / metals) for the allocation
        // doughnut chart in the chart column of the home screen.
        try {
            model.addAttribute("allocationJson",
                    objectMapper.writeValueAsString(portfolioValuationService.getPortfolioAllocation()));
        } catch (Exception ex) {
            log.warn("Failed to compute portfolio allocation: {}", ex.getMessage());
            model.addAttribute("allocationJson", "null");
        }

        Map<String, Double> balancesByCurrency = new LinkedHashMap<>();
        try {
            PortfolioSummaryDto summary = portfolioValuationService.getPortfolioSummary();
            model.addAttribute("portfolioSummary", summary);
            if (summary != null && summary.balancesByCurrency() != null) {
                summary.balancesByCurrency().forEach((currency, balance) ->
                        balancesByCurrency.put(currency.name(), balance.doubleValue()));
            }
        } catch (Exception ex) {
            log.warn("Failed to compute portfolio summary: {}", ex.getMessage());
        }

        // "Total Balance Market price": the same account balances with the
        // whole portfolio expressed in every currency at the market exchange
        // rates the user entered in "Settings -> Exchange Rates" (each other
        // holding converted at buy(held) / sell(target) of the user quotes),
        // with the precious metals valued at the prices the user entered in
        // "Settings -> Set Metal Prices". "marketRatesSavedAt" is the date
        // the market rates were last saved.
        try {
            model.addAttribute("marketSummary",
                    portfolioValuationService.getMarketPricePortfolioSummary());
        } catch (Exception ex) {
            log.warn("Failed to compute the market-price portfolio summary: {}", ex.getMessage());
            model.addAttribute("marketSummary", null);
        }
        try {
            model.addAttribute("marketRatesSavedAt",
                    marketCurrencyExchangeService.findLastSavedAt().orElse(null));
        } catch (Exception ex) {
            log.warn("Failed to load the market rates save date: {}", ex.getMessage());
            model.addAttribute("marketRatesSavedAt", null);
        }

        try {
            // Per-currency balances pre-fill the PV input of the savings block (numbers only)
            model.addAttribute("balancesJson", objectMapper.writeValueAsString(balancesByCurrency));
            // The default (UAH) estimate ships inline; other currencies load on demand via the API below
            InflationEstimateDto estimate = inflationEstimateService.getInflationEstimate(Currency.UAH);
            model.addAttribute("estimateJson", objectMapper.writeValueAsString(estimate));
        } catch (Exception ex) {
            log.warn("Failed to prepare the savings projection payload: {}", ex.getMessage());
        }

        return "home";
    }

    /**
     * Bootstrap inflation estimate for one currency's own economy:
     * UAH - NBU annual CPI, EUR - World Bank Euro Area, USD - StatBureau US.
     * Responds 204 (no content) when no reliable series could be resolved,
     * and 400 for an unknown currency code.
     */
    @GetMapping("/api/inflation/estimate")
    @ResponseBody
    public ResponseEntity<InflationEstimateDto> inflationEstimate(@RequestParam String currency) {
        Currency parsed;
        try {
            parsed = Currency.valueOf(currency.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.badRequest().build();
        }
        InflationEstimateDto estimate = inflationEstimateService.getInflationEstimate(parsed);
        return estimate != null ? ResponseEntity.ok(estimate) : ResponseEntity.noContent().build();
    }

    /**
     * Step-function balance history per currency for the home page chart:
     * only deposits, withdrawals and credited deposit interest shape the
     * function, because transfers between the user's own accounts do not
     * change the total held in a currency.
     */
    @GetMapping("/api/balance-history")
    @ResponseBody
    public ResponseEntity<BalanceHistoryDto> balanceHistory() {
        return ResponseEntity.ok(balanceHistoryService.getBalanceHistory());
    }

    /**
     * Step-function balance history of ONE account, consumed by the chart on
     * the account's transactions page. Money accounts plot their own balance
     * (every transaction type counts, transfers included); precious metal
     * accounts plot the grams held, keyed by the NBU banking-metal symbol.
     * Responds 404 for an unknown account id.
     */
    @GetMapping("/api/accounts/{accountId}/balance-history")
    @ResponseBody
    public ResponseEntity<BalanceHistoryDto> accountBalanceHistory(@PathVariable Long accountId) {
        try {
            return ResponseEntity.ok(balanceHistoryService.getAccountBalanceHistory(accountId));
        } catch (AccountNotFoundException ex) {
            return ResponseEntity.notFound().build();
        }
    }

    @GetMapping({"/interest-calculator", "interest-calc"})
    public String interestCalculator(Model model) {
        return "gross-interest";
    }

    @GetMapping({"/sample-data"})
    public String installSampleData(Model model) {
        DataInitializer dataInitializer = new DataInitializer(accountRepository, cashAccountService, depositAccountService, preciousMetalAccountService, transactionService, transferService);
        dataInitializer.run();

        return "home";
    }

}
