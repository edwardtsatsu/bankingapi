package com.etranzact.etranzact.service.impl;

import com.etranzact.etranzact.audit.Audited;
import com.etranzact.etranzact.command.DepositCommand;
import com.etranzact.etranzact.command.TransactionCommandHandler;
import com.etranzact.etranzact.command.TransferCommand;
import com.etranzact.etranzact.command.WithdrawCommand;
import com.etranzact.etranzact.domain.entity.Account;
import com.etranzact.etranzact.domain.entity.Customer;
import com.etranzact.etranzact.domain.entity.Transaction;
import com.etranzact.etranzact.domain.enums.AccountStatus;
import com.etranzact.etranzact.domain.enums.TransactionType;
import com.etranzact.etranzact.dto.request.*;
import com.etranzact.etranzact.dto.response.AccountResponse;
import com.etranzact.etranzact.dto.response.TransactionResponse;
import com.etranzact.etranzact.exception.AccountNotFoundException;
import com.etranzact.etranzact.exception.CustomerNotFoundException;
import com.etranzact.etranzact.exception.InvalidOperationException;
import com.etranzact.etranzact.exception.UnauthorizedAccountAccessException;
import com.etranzact.etranzact.mapper.AccountMapper;
import com.etranzact.etranzact.repository.AccountRepository;
import com.etranzact.etranzact.repository.CustomerRepository;
import com.etranzact.etranzact.repository.TransactionRepository;
import com.etranzact.etranzact.service.AccountService;
import com.etranzact.etranzact.service.ServiceContext;
import com.etranzact.etranzact.util.CurrencyUtils;
import com.etranzact.etranzact.util.ReferenceGenerator;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.cache.annotation.Caching;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

import static com.etranzact.etranzact.config.CacheConfig.ACCOUNT_CACHE;
import static com.etranzact.etranzact.config.CacheConfig.ACCOUNTS_CACHE;
import static com.etranzact.etranzact.config.CacheConfig.TRANSACTIONS_CACHE;

import static com.etranzact.etranzact.domain.specification.AccountSpecifications.belongsToCustomer;

@Service("coreAccountService")
@RequiredArgsConstructor
@Slf4j
public class AccountServiceImpl implements AccountService {

    private static final int MAX_ACCOUNT_NUMBER_ATTEMPTS = 5;

    private final AccountRepository accountRepository;
    private final CustomerRepository customerRepository;
    private final TransactionRepository transactionRepository;
    private final TransactionCommandHandler commandHandler;
    private final AccountMapper accountMapper;
    private final PasswordEncoder passwordEncoder;

    @Override
    @Transactional
    @Audited(action = "CREATE_ACCOUNT")
    @CacheEvict(value = ACCOUNTS_CACHE, key = "#context.userEmail()")
    public AccountResponse createAccount(CreateAccountRequest request, ServiceContext context) {
        Customer customer = customerRepository.findByEmail(context.userEmail())
                .orElseThrow(() -> new CustomerNotFoundException(context.userEmail()));

        String currency = (request.getCurrency() != null ? request.getCurrency() : "GHS").toUpperCase();
        String accountNumber = generateUniqueAccountNumber();
        Long initialMinor = CurrencyUtils.toMinorUnits(request.getInitialDeposit(), currency);

        Account account = Account.builder()
                .accountNumber(accountNumber)
                .accountType(request.getAccountType())
                .balance(initialMinor)
                .currency(currency)
                .status(AccountStatus.ACTIVE)
                .customer(customer)
                .build();
        account = accountRepository.save(account);

        if (initialMinor > 0) {
            transactionRepository.save(Transaction.builder()
                    .account(account)
                    .type(TransactionType.DEPOSIT)
                    .amount(initialMinor)
                    .balanceAfter(initialMinor)
                    .currency(currency)
                    .reference(ReferenceGenerator.transactionReference())
                    .description("Initial deposit")
                    .build());
        }

        log.info("Created {} ({}) account {} for {}", request.getAccountType(),
                currency, accountNumber, context.userEmail());
        return accountMapper.toAccountResponse(account);
    }

    @Override
    @Transactional(readOnly = true)
    @Cacheable(value = ACCOUNTS_CACHE, key = "#context.userEmail()")
    public List<AccountResponse> getAccounts(ServiceContext context) {
        Customer customer = customerRepository.findByEmail(context.userEmail())
                .orElseThrow(() -> new CustomerNotFoundException(context.userEmail()));
        return accountRepository.findAll(belongsToCustomer(customer.getId()))
                .stream().map(accountMapper::toAccountResponse).toList();
    }

    @Override
    @Transactional(readOnly = true)
    @Cacheable(value = ACCOUNT_CACHE, key = "#accountId")
    public AccountResponse getAccount(UUID accountId, ServiceContext context) {
        Account account = accountRepository.findByIdWithCustomer(accountId)
                .orElseThrow(() -> new AccountNotFoundException(accountId));
        verifyOwnership(account, context.userEmail());
        return accountMapper.toAccountResponse(account);
    }

    @Override
    @Caching(evict = {
        @CacheEvict(value = ACCOUNT_CACHE, key = "#accountId"),
        @CacheEvict(value = TRANSACTIONS_CACHE, key = "#accountId"),
        @CacheEvict(value = ACCOUNTS_CACHE, key = "#context.userEmail()")
    })
    public AccountResponse deposit(UUID accountId, DepositRequest request, ServiceContext context, String idempotencyKey) {
        return commandHandler.handle(new DepositCommand(accountId, request, context, idempotencyKey));
    }

    @Override
    @Caching(evict = {
        @CacheEvict(value = ACCOUNT_CACHE, key = "#accountId"),
        @CacheEvict(value = TRANSACTIONS_CACHE, key = "#accountId"),
        @CacheEvict(value = ACCOUNTS_CACHE, key = "#context.userEmail()")
    })
    public AccountResponse withdraw(UUID accountId, WithdrawalRequest request, ServiceContext context, String idempotencyKey) {
        return commandHandler.handle(new WithdrawCommand(accountId, request, context, idempotencyKey));
    }

    @Override
    @Caching(evict = {
        @CacheEvict(value = ACCOUNT_CACHE, allEntries = true),
        @CacheEvict(value = TRANSACTIONS_CACHE, allEntries = true),
        @CacheEvict(value = ACCOUNTS_CACHE, key = "#context.userEmail()")
    })
    public AccountResponse transfer(UUID fromAccountId, TransferRequest request, ServiceContext context, String idempotencyKey) {
        return commandHandler.handle(new TransferCommand(fromAccountId, request, context, idempotencyKey));
    }

    @Override
    @Transactional
    @Audited(action = "CLOSE_ACCOUNT")
    @Caching(evict = {
        @CacheEvict(value = ACCOUNT_CACHE, key = "#accountId"),
        @CacheEvict(value = TRANSACTIONS_CACHE, key = "#accountId"),
        @CacheEvict(value = ACCOUNTS_CACHE, key = "#context.userEmail()")
    })
    public AccountResponse closeAccount(UUID accountId, ServiceContext context) {
        Account account = accountRepository.findByIdWithLock(accountId)
                .orElseThrow(() -> new AccountNotFoundException(accountId));
        verifyOwnership(account, context.userEmail());

        if (account.getStatus() == AccountStatus.CLOSED) {
            throw new InvalidOperationException("Account is already closed");
        }
        if (account.getBalance() != 0) {
            throw new InvalidOperationException(
                    "Account balance must be zero before closing. Current balance: "
                    + CurrencyUtils.toMajorUnits(account.getBalance(), account.getCurrency())
                    + " " + account.getCurrency());
        }
        account.setStatus(AccountStatus.CLOSED);
        account = accountRepository.save(account);
        log.info("Closed account {}", account.getAccountNumber());
        return accountMapper.toAccountResponse(account);
    }

    @Override
    @Transactional(readOnly = true)
    @Cacheable(value = TRANSACTIONS_CACHE, key = "#accountId + ':' + #pageable.pageNumber + ':' + #pageable.pageSize + ':' + #pageable.sort")
    public Page<TransactionResponse> getTransactionHistory(UUID accountId, ServiceContext context, Pageable pageable) {
        Account account = accountRepository.findByIdWithCustomer(accountId)
                .orElseThrow(() -> new AccountNotFoundException(accountId));
        verifyOwnership(account, context.userEmail());
        return transactionRepository.findByAccountIdOrderByCreatedAtDesc(accountId, pageable)
                .map(accountMapper::toTransactionResponse);
    }

    @Override
    @Transactional
    public void setTransactionPin(SetPinRequest request, ServiceContext context) {
        if (!request.getPin().equals(request.getConfirmPin())) {
            throw new InvalidOperationException("PIN and confirm PIN do not match");
        }
        Customer customer = customerRepository.findByEmail(context.userEmail())
                .orElseThrow(() -> new CustomerNotFoundException(context.userEmail()));
        customer.setTransactionPin(passwordEncoder.encode(request.getPin()));
        customerRepository.save(customer);
        log.info("Transaction PIN updated for customer: {}", context.userEmail());
    }

    private void verifyOwnership(Account account, String userEmail) {
        if (!account.getCustomer().getEmail().equals(userEmail)) {
            throw new UnauthorizedAccountAccessException();
        }
    }

    private String generateUniqueAccountNumber() {
        for (int attempt = 0; attempt < MAX_ACCOUNT_NUMBER_ATTEMPTS; attempt++) {
            String number = ReferenceGenerator.accountNumber();
            if (!accountRepository.existsByAccountNumber(number)) return number;
        }
        throw new DataIntegrityViolationException(
                "Unable to generate unique account number after " + MAX_ACCOUNT_NUMBER_ATTEMPTS + " attempts");
    }
}
