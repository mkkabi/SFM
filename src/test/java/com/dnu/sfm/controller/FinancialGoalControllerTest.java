package com.dnu.sfm.controller;

import com.dnu.sfm.dto.FinancialGoalFormDto;
import com.dnu.sfm.dto.GoalAllocationDetailDto;
import com.dnu.sfm.dto.GoalProgressDto;
import com.dnu.sfm.dto.GoalTrajectoryPointDto;
import com.dnu.sfm.dto.InflationEstimateDto;
import com.dnu.sfm.dto.ScenarioProjectionDto;
import com.dnu.sfm.exception.GoalNotFoundException;
import com.dnu.sfm.i18n.UserMessages;
import com.dnu.sfm.model.CashAccount;
import com.dnu.sfm.model.Currency;
import com.dnu.sfm.model.GoalStatus;
import com.dnu.sfm.service.AccountService;
import com.dnu.sfm.service.FinancialGoalService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.validation.BindingResult;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

/**
 * Web-layer tests of the financial-goal controller. The slice renders the
 * real Thymeleaf templates, so every test also exercises the goals dashboard,
 * the goal form and the goal details view (including the pre-serialized
 * projection payload for the Chart.js script).
 */
@WebMvcTest(FinancialGoalController.class)
@Import(UserMessages.class)
class FinancialGoalControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private FinancialGoalService financialGoalService;

    @MockBean
    private AccountService accountService;

    // ------------------------------------------------------------------
    // Goals dashboard
    // ------------------------------------------------------------------

    @Test
    @DisplayName("GET /goals renders the dashboard with the goals attribute")
    void listGoalsRendersViewWithModel() throws Exception {
        given(financialGoalService.getAllGoalProgress()).willReturn(List.of(progress()));

        mockMvc.perform(get("/goals"))
                .andExpect(status().isOk())
                .andExpect(view().name("goals"))
                .andExpect(model().attributeExists("goals"))
                .andExpect(model().attribute("goals", hasSize(1)));
    }

    @Test
    @DisplayName("GET /goals renders the empty state when no goals exist")
    void listGoalsRendersEmptyState() throws Exception {
        given(financialGoalService.getAllGoalProgress()).willReturn(List.of());

        mockMvc.perform(get("/goals"))
                .andExpect(status().isOk())
                .andExpect(view().name("goals"))
                .andExpect(model().attribute("goals", hasSize(0)));
    }

    // ------------------------------------------------------------------
    // Create goal
    // ------------------------------------------------------------------

    @Test
    @DisplayName("GET /goals/new prepares an empty form with dropdown and allocation attributes")
    void showCreateFormPreparesEmptyForm() throws Exception {
        given(accountService.getAllAccounts()).willReturn(List.of(cash(5L, "Joint Savings")));
        given(financialGoalService.getRemainingAllocatablePercent(eq(5L), isNull()))
                .willReturn(new BigDecimal("100.0000"));

        mockMvc.perform(get("/goals/new"))
                .andExpect(status().isOk())
                .andExpect(view().name("goal-form"))
                .andExpect(model().attributeExists("goal", "currencies", "statuses", "accounts",
                        "accountsById", "remainingAllocations"))
                .andExpect(model().attribute("currencies", Currency.values()))
                .andExpect(model().attribute("statuses", GoalStatus.values()));
    }

    @Test
    @DisplayName("POST /goals/new with valid input creates the goal and redirects to /goals with a flash message")
    void createGoalWithValidInput() throws Exception {
        given(financialGoalService.createGoal(any(FinancialGoalFormDto.class))).willReturn(progress());

        mockMvc.perform(post("/goals/new")
                        .param("name", "Apartment")
                        .param("targetAmountToday", "1000000.00")
                        .param("currency", "UAH")
                        .param("targetDate", LocalDate.now().plusYears(10).toString())
                        .param("status", "ACTIVE")
                        .param("allocations[0].accountId", "5")
                        .param("allocations[0].allocationPercent", "50"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/goals"))
                .andExpect(flash().attributeExists("successMessage"));

        then(financialGoalService).should().createGoal(any(FinancialGoalFormDto.class));
    }

    @Test
    @DisplayName("POST /goals/new with a negative amount re-renders the form with a field error")
    void createGoalWithNegativeAmountShowsValidationErrors() throws Exception {
        mockMvc.perform(post("/goals/new")
                        .param("name", "Apartment")
                        .param("targetAmountToday", "-5")
                        .param("currency", "UAH")
                        .param("targetDate", LocalDate.now().plusYears(10).toString())
                        .param("status", "ACTIVE"))
                .andExpect(status().isOk())
                .andExpect(view().name("goal-form"))
                .andExpect(model().attributeExists("goal"))
                .andExpect(model().attributeHasFieldErrors("goal", "targetAmountToday"));

        then(financialGoalService).should(never()).createGoal(any());
    }

    @Test
    @DisplayName("POST /goals/new with a past target date re-renders the form with a field error")
    void createGoalWithPastTargetDateShowsValidationErrors() throws Exception {
        mockMvc.perform(post("/goals/new")
                        .param("name", "Apartment")
                        .param("targetAmountToday", "1000000.00")
                        .param("currency", "UAH")
                        .param("targetDate", LocalDate.now().minusYears(1).toString())
                        .param("status", "ACTIVE"))
                .andExpect(status().isOk())
                .andExpect(view().name("goal-form"))
                .andExpect(model().attributeHasFieldErrors("goal", "targetDate"));

        then(financialGoalService).should(never()).createGoal(any());
    }

    @Test
    @DisplayName("POST /goals/new with the same account twice re-renders the form with the duplicate-allocation error")
    void createGoalWithDuplicateAllocationShowsGlobalError() throws Exception {
        mockMvc.perform(post("/goals/new")
                        .param("name", "Apartment")
                        .param("targetAmountToday", "1000000.00")
                        .param("currency", "UAH")
                        .param("targetDate", LocalDate.now().plusYears(10).toString())
                        .param("status", "ACTIVE")
                        .param("allocations[0].accountId", "5")
                        .param("allocations[0].allocationPercent", "30")
                        .param("allocations[1].accountId", "5")
                        .param("allocations[1].allocationPercent", "30"))
                .andExpect(status().isOk())
                .andExpect(view().name("goal-form"))
                .andExpect(result -> hasDuplicateAllocationError(result))
                .andExpect(result -> assertThat(result.getResponse().getContentAsString())
                        .contains("merge its shares into a single allocation"));

        then(financialGoalService).should(never()).createGoal(any());
    }

    @Test
    @DisplayName("POST /goals/new keeps the submitted allocation share and localizes the overbooking message")
    void createGoalRejectedByServiceKeepsSubmittedRows() throws Exception {
        given(accountService.getAllAccounts()).willReturn(List.of(cash(5L, "Joint Savings")));
        given(financialGoalService.getRemainingAllocatablePercent(eq(5L), isNull()))
                .willReturn(new BigDecimal("100.0000"));
        given(financialGoalService.createGoal(any(FinancialGoalFormDto.class)))
                .willThrow(new IllegalStateException(
                        "Account 'Joint Savings' cannot be allocated 50%: 60.0000% are already assigned to other goals, "
                                + "which would overbook the account to 110.0000% (100% max)."));

        mockMvc.perform(post("/goals/new")
                        .param("name", "Apartment")
                        .param("targetAmountToday", "1000000.00")
                        .param("currency", "UAH")
                        .param("targetDate", LocalDate.now().plusYears(10).toString())
                        .param("status", "ACTIVE")
                        .param("allocations[0].accountId", "5")
                        .param("allocations[0].allocationPercent", "50"))
                .andExpect(status().isOk())
                .andExpect(view().name("goal-form"))
                .andExpect(result -> hasGlobalError(result))
                .andExpect(model().attributeExists("remainingAllocations"))
                .andExpect(result -> assertThat(result.getResponse().getContentAsString()).contains("value=\"50\""));
    }

    // ------------------------------------------------------------------
    // Goal details + projection API
    // ------------------------------------------------------------------

    @Test
    @DisplayName("GET /goals/{id} renders the projection details view")
    void goalDetailsRenderView() throws Exception {
        given(financialGoalService.getGoalProgress(1L)).willReturn(progress());

        mockMvc.perform(get("/goals/1"))
                .andExpect(status().isOk())
                .andExpect(view().name("goal-details"))
                .andExpect(model().attributeExists("goal", "goalJson"));
    }

    @Test
    @DisplayName("GET /goals/{id} for an unknown goal redirects to /goals with a localized error message")
    void goalDetailsUnknownGoalRedirectsWithError() throws Exception {
        given(financialGoalService.getGoalProgress(42L)).willThrow(new GoalNotFoundException(42L));

        mockMvc.perform(get("/goals/42"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/goals"))
                .andExpect(flash().attribute("errorMessage", "Financial goal with id 42 not found."));
    }

    @Test
    @DisplayName("GET /goals/api/{id}/projection returns the full projection JSON")
    void projectionEndpointReturnsJson() throws Exception {
        given(financialGoalService.getGoalProgress(1L)).willReturn(progress());

        mockMvc.perform(get("/goals/api/1/projection"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Apartment"))
                .andExpect(jsonPath("$.currency").value("UAH"))
                .andExpect(jsonPath("$.inflationAvailable").value(true))
                .andExpect(jsonPath("$.expected.annualInflationPercent").value(10.0))
                .andExpect(jsonPath("$.trajectory", hasSize(2)));
    }

    @Test
    @DisplayName("GET /goals/api/{id}/projection responds 404 when the goal does not exist")
    void projectionEndpointReturns404ForUnknownGoal() throws Exception {
        given(financialGoalService.getGoalProgress(42L)).willThrow(new GoalNotFoundException(42L));

        mockMvc.perform(get("/goals/api/42/projection"))
                .andExpect(status().isNotFound());
    }

    // ------------------------------------------------------------------
    // Edit goal
    // ------------------------------------------------------------------

    @Test
    @DisplayName("GET /goals/{id}/edit pre-populates the form with the stored allocation percentage")
    void showEditFormPreparesForm() throws Exception {
        given(financialGoalService.getGoalProgress(1L)).willReturn(progress());
        given(accountService.getAllAccounts()).willReturn(List.of(cash(5L, "Joint Savings")));
        given(financialGoalService.getRemainingAllocatablePercent(eq(5L), eq(1L)))
                .willReturn(new BigDecimal("0.0000"));

        mockMvc.perform(get("/goals/1/edit"))
                .andExpect(status().isOk())
                .andExpect(view().name("goal-form"))
                .andExpect(model().attributeExists("goal"))
                .andExpect(result -> assertThat(result.getResponse().getContentAsString()).contains("value=\"100.0000\""));
    }

    @Test
    @DisplayName("POST /goals/{id}/edit with valid input updates the goal and redirects to its details")
    void updateGoalWithValidInput() throws Exception {
        given(financialGoalService.updateGoal(eq(1L), any(FinancialGoalFormDto.class))).willReturn(progress());

        mockMvc.perform(post("/goals/1/edit")
                        .param("name", "Apartment")
                        .param("targetAmountToday", "1000000.00")
                        .param("currency", "UAH")
                        .param("targetDate", LocalDate.now().plusYears(10).toString())
                        .param("status", "ACTIVE")
                        .param("allocations[0].accountId", "5")
                        .param("allocations[0].allocationPercent", "50"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/goals/1"))
                .andExpect(flash().attributeExists("successMessage"));

        then(financialGoalService).should().updateGoal(eq(1L), any(FinancialGoalFormDto.class));
    }

    // ------------------------------------------------------------------
    // Delete goal
    // ------------------------------------------------------------------

    @Test
    @DisplayName("POST /goals/{id}/delete removes the goal and redirects to /goals with a flash message")
    void deleteGoalRedirectsWithSuccess() throws Exception {
        given(financialGoalService.getGoalProgress(1L)).willReturn(progress());

        mockMvc.perform(post("/goals/1/delete"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/goals"))
                .andExpect(flash().attributeExists("successMessage"));

        verify(financialGoalService).deleteGoal(1L);
    }

    // ------------------------------------------------------------------
    // Fixtures
    // ------------------------------------------------------------------

    /** Asserts that the "goal" form carries at least one global (object-level) validation error. */
    private static void hasGlobalError(MvcResult result) {
        BindingResult bindingResult = (BindingResult) result.getModelAndView().getModelMap()
                .get("org.springframework.validation.BindingResult.goal");
        assertThat(bindingResult).as("binding result for the goal form").isNotNull();
        assertThat(bindingResult.getGlobalErrors()).isNotEmpty();
    }

    /**
     * Asserts that the {@code @AssertTrue} duplicate-allocation rule fired on
     * the form bean (property-level constraint of the
     * {@code hasUniqueAllocatedAccounts} helper).
     */
    private static void hasDuplicateAllocationError(MvcResult result) {
        BindingResult bindingResult = (BindingResult) result.getModelAndView().getModelMap()
                .get("org.springframework.validation.BindingResult.goal");
        assertThat(bindingResult).as("binding result for the goal form").isNotNull();
        assertThat(bindingResult.getFieldErrors())
                .anySatisfy(error -> assertThat(error.getField()).isEqualTo("uniqueAllocatedAccounts"));
    }

    private static CashAccount cash(Long id, String name) {
        CashAccount account = new CashAccount();
        account.setId(id);
        account.setName(name);
        account.setBalance(new BigDecimal("100000"));
        account.setCurrency(Currency.UAH);
        return account;
    }

    /** A fully-populated progress snapshot of the goal "Apartment" (id 1). */
    private static GoalProgressDto progress() {
        LocalDate targetDate = LocalDate.now().plusYears(20);
        return new GoalProgressDto(
                1L,
                "Apartment",
                "Down payment for the apartment",
                Currency.UAH,
                LocalDate.now().minusMonths(1),
                targetDate,
                GoalStatus.ACTIVE,
                20.0,
                new BigDecimal("1000000.00"),
                new BigDecimal("100000.00"),
                new BigDecimal("900000.00"),
                new BigDecimal("10.00"),
                new BigDecimal("3750.00"),
                new BigDecimal("45000.00"),
                List.of(new GoalAllocationDetailDto(
                        5L, "Joint Savings", "Cash", Currency.UAH,
                        new BigDecimal("100.0000"),
                        new BigDecimal("100000.00"),
                        new BigDecimal("100000.00"))),
                true,
                new InflationEstimateDto(10.0, 6.0, 14.0, 0.8, 0.95, 10_000, 20, 2005, 2025, "test series"),
                scenario("Pessimistic", 14.0, "13704960.14", "7293.65", "92.71", "51404.19"),
                scenario("Expected", 10.0, "6736448.13", "14864.36", "85.14", "25379.35"),
                scenario("Optimistic", 6.0, "3207137.43", "31180.46", "68.82", "12062.52"),
                List.of(
                        new GoalTrajectoryPointDto(0, LocalDate.now().getYear(),
                                new BigDecimal("1000000.00"),
                                new BigDecimal("1000000.00"), new BigDecimal("1000000.00"), new BigDecimal("1000000.00"),
                                new BigDecimal("100000.00"), new BigDecimal("100000.00"), new BigDecimal("100000.00")),
                        new GoalTrajectoryPointDto(1, LocalDate.now().getYear() + 1,
                                new BigDecimal("1000000.00"),
                                new BigDecimal("1100000.00"), new BigDecimal("1140000.00"), new BigDecimal("1060000.00"),
                                new BigDecimal("90909.09"), new BigDecimal("87719.30"), new BigDecimal("94339.62"))));
    }

    private static ScenarioProjectionDto scenario(String name, double rate, String futureNominal,
            String purchasingPower, String erosion, String finalYearMonthly) {
        return new ScenarioProjectionDto(name, rate,
                new BigDecimal(futureNominal),
                new BigDecimal(purchasingPower),
                new BigDecimal(erosion),
                new BigDecimal(finalYearMonthly));
    }
}
