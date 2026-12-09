
package com.dnu.sfm.config;

import com.dnu.sfm.dto.AccountDto;
import com.dnu.sfm.dto.DepositAccountDto;
import com.dnu.sfm.dto.PreciousMetalAccountDto;
import com.dnu.sfm.model.AccountStatus;
import com.dnu.sfm.model.CashAccount;
import com.dnu.sfm.model.Currency;
import com.dnu.sfm.model.DepositAccount;
import com.dnu.sfm.model.GoldAccount;
import com.dnu.sfm.model.MetalType;
import com.dnu.sfm.model.SilverAccount;
import com.dnu.sfm.model.TransactionType;
import com.dnu.sfm.repository.AccountRepository;
import com.dnu.sfm.service.CashAccountService;
import com.dnu.sfm.service.DepositAccountService;
import com.dnu.sfm.service.PreciousMetalAccountService;
import com.dnu.sfm.service.TransactionService;
import com.dnu.sfm.service.TransferService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.CommandLineRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Slf4j
//@Component
//@Profile("!test")
@RequiredArgsConstructor
public class DataInitializer implements CommandLineRunner {

    private final AccountRepository accountRepository;
    private final CashAccountService cashAccountService;
    private final DepositAccountService depositAccountService;
    private final PreciousMetalAccountService preciousMetalAccountService;
    private final TransactionService transactionService;
    private final TransferService transferService;

    @Override
    public void run(String... args) {
        if (accountRepository.count() > 0) {
            log.info("Database already populated. Skipping test data seed.");
            return;
        }

        LocalDate now = LocalDate.now();

        // 1. Create Cash Accounts with explicit historical start dates
        CashAccount uahSalary = cashAccountService.createCashAccount(new AccountDto(
                null,
                "UAH Main Salary Card",
                new BigDecimal("65000.00"), // opening deposit inherits startDate below
                Currency.UAH,
                AccountStatus.ACTIVE,
                now.minusMonths(6)
        ));

        CashAccount usdSavings = cashAccountService.createCashAccount(new AccountDto(
                null,
                "USD Emergency Fund",
                new BigDecimal("3200.00"),
                Currency.USD,
                AccountStatus.ACTIVE,
                now.minusMonths(4)
        ));

        // 2. Create Active Deposit Account (Starts 2 months ago, 12M term -> matures in 10 months)
        DepositAccount uahDeposit = depositAccountService.createDepositAccount(new DepositAccountDto(
                null,
                "Monobank Term 12M",
                new BigDecimal("30000.00"), // initial deposit stamped at startDate (2 months ago)
                Currency.UAH,
                new BigDecimal("15.5000"),  // 15.5% p.a.
                new BigDecimal("19.5000"),  // 19.5% tax
                now.minusMonths(2),
                12,                         // 12 months term
                BigDecimal.ZERO
        ));

        // 3. Create a Deposit that already reached maturity (for testing close & payout)
        DepositAccount maturedUsdDeposit = depositAccountService.createDepositAccount(new DepositAccountDto(
                null,
                "PrivatBank Matured USD Deposit",
                new BigDecimal("1000.00"),
                Currency.USD,
                new BigDecimal("3.0000"),
                new BigDecimal("19.5000"),
                now.minusMonths(7),
                6,                          // 6 months term (matured 1 month ago)
                BigDecimal.ZERO
        ));

        // 4. (Optional) Simulate a historical top-up with a backdated timestamp
        LocalDateTime topUpDate = now.minusMonths(1).atTime(14, 30);
        uahDeposit.setBalance(uahDeposit.getBalance().add(new BigDecimal("5000.00")));
        accountRepository.save(uahDeposit);
        transactionService.recordTransaction(
                uahDeposit,
                TransactionType.DEPOSIT,
                new BigDecimal("5000.00"),
                topUpDate
        );

        // 5. Transfer funds between active accounts today
        transferService.transfer(uahSalary.getId(), uahDeposit.getId(), new BigDecimal("2000.00"));

        // 6. Precious metal accounts: gold + silver with historical movements.
        //    Accounts start empty; every movement below registers a metal
        //    transaction (weight, price per gram, date, metal type).
        GoldAccount goldVault = (GoldAccount) preciousMetalAccountService.createAccount(new PreciousMetalAccountDto(
                null,
                "Gold Bullion Vault",
                MetalType.GOLD,
                Currency.USD,
                AccountStatus.ACTIVE,
                now.minusMonths(3),
                BigDecimal.ZERO,
                null
        ));
        preciousMetalAccountService.addMetal(goldVault.getId(), MetalType.GOLD,
                new BigDecimal("50.000"), new BigDecimal("65.0000"), now.minusMonths(3));
        preciousMetalAccountService.addMetal(goldVault.getId(), MetalType.GOLD,
                new BigDecimal("25.000"), new BigDecimal("70.0000"), now.minusMonths(1));
        preciousMetalAccountService.withdrawMetal(goldVault.getId(), MetalType.GOLD,
                new BigDecimal("10.000"), new BigDecimal("75.0000"), now.minusDays(10));

        SilverAccount silverCollection = (SilverAccount) preciousMetalAccountService.createAccount(new PreciousMetalAccountDto(
                null,
                "Silver Collection",
                MetalType.SILVER,
                Currency.USD,
                AccountStatus.ACTIVE,
                now.minusMonths(2),
                BigDecimal.ZERO,
                null
        ));
        preciousMetalAccountService.addMetal(silverCollection.getId(), MetalType.SILVER,
                new BigDecimal("500.000"), new BigDecimal("0.7500"), now.minusMonths(2));

        log.info("Initialized test accounts: Salary ID={}, Deposit ID={}, Matured Deposit ID={}, Gold ID={}, Silver ID={}",
                uahSalary.getId(), uahDeposit.getId(), maturedUsdDeposit.getId(),
                goldVault.getId(), silverCollection.getId());
    }
}