package com.etranzact.etranzact.service;

import com.etranzact.etranzact.command.DepositCommand;
import com.etranzact.etranzact.command.TransactionCommandHandler;
import com.etranzact.etranzact.command.TransferCommand;
import com.etranzact.etranzact.command.WithdrawCommand;
import com.etranzact.etranzact.domain.entity.Account;
import com.etranzact.etranzact.domain.entity.Customer;
import com.etranzact.etranzact.domain.entity.Transaction;
import com.etranzact.etranzact.domain.enums.AccountStatus;
import com.etranzact.etranzact.domain.enums.AccountType;
import com.etranzact.etranzact.dto.request.CreateAccountRequest;
import com.etranzact.etranzact.dto.request.DepositRequest;
import com.etranzact.etranzact.dto.request.SetPinRequest;
import com.etranzact.etranzact.dto.request.TransferRequest;
import com.etranzact.etranzact.dto.request.WithdrawalRequest;
import com.etranzact.etranzact.dto.response.AccountResponse;
import com.etranzact.etranzact.exception.AccountClosedException;
import com.etranzact.etranzact.exception.CustomerNotFoundException;
import com.etranzact.etranzact.exception.InsufficientFundsException;
import com.etranzact.etranzact.exception.InvalidOperationException;
import com.etranzact.etranzact.exception.UnauthorizedAccountAccessException;
import com.etranzact.etranzact.infrastructure.cache.IdempotencyCache;
import com.etranzact.etranzact.mapper.AccountMapper;
import com.etranzact.etranzact.repository.AccountRepository;
import com.etranzact.etranzact.repository.CustomerRepository;
import com.etranzact.etranzact.repository.IdempotencyKeyRepository;
import com.etranzact.etranzact.repository.TransactionRepository;
import com.etranzact.etranzact.service.impl.AccountServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AccountServiceTest {

    @Mock private AccountRepository accountRepository;
    @Mock private CustomerRepository customerRepository;
    @Mock private TransactionRepository transactionRepository;
    @Mock private TransactionCommandHandler commandHandler;
    @Mock private AccountMapper accountMapper;
    @Mock private PasswordEncoder passwordEncoder;

    @InjectMocks private AccountServiceImpl accountService;

    @Mock private IdempotencyKeyRepository idempotencyKeyRepository;
    @Mock private IdempotencyCache idempotencyCache;

    private TransactionCommandHandler realCommandHandler;

    private Customer customer;
    private Account account;
    private UUID accountId;
    private static final String CUSTOMER_EMAIL = "test@example.com";
    private static final String RAW_PIN = "1234";
    private static final String HASHED_PIN = "$2a$hashed";
    private static final Long INITIAL_BALANCE_PESEWAS = 1000L;

    @BeforeEach
    void setUp() {
        accountId = UUID.randomUUID();

        customer = Customer.builder()
                .id(UUID.randomUUID()).firstName("John").lastName("Doe")
                .email(CUSTOMER_EMAIL).password("encoded").transactionPin(HASHED_PIN)
                .build();

        account = Account.builder()
                .id(accountId).accountNumber("ACC123")
                .accountType(AccountType.SAVINGS).balance(INITIAL_BALANCE_PESEWAS)
                .currency("GHS").status(AccountStatus.ACTIVE)
                .customer(customer).version(0L)
                .build();

        realCommandHandler = new TransactionCommandHandler(
                accountRepository, transactionRepository,
                idempotencyKeyRepository, idempotencyCache, new AccountMapper());
    }

    private ServiceContext ctx() {
        return ServiceContext.of(CUSTOMER_EMAIL);
    }

    private DepositRequest depositRequest(String amount) {
        DepositRequest req = new DepositRequest();
        req.setAmount(new BigDecimal(amount));
        req.setDescription("Test");
        req.setPin(RAW_PIN);
        return req;
    }

    private WithdrawalRequest withdrawalRequest(String amount) {
        WithdrawalRequest req = new WithdrawalRequest();
        req.setAmount(new BigDecimal(amount));
        req.setDescription("Test");
        req.setPin(RAW_PIN);
        return req;
    }

    private TransferRequest transferRequest(String toAccountNumber, String amount) {
        TransferRequest req = new TransferRequest();
        req.setToAccountNumber(toAccountNumber);
        req.setAmount(new BigDecimal(amount));
        req.setDescription("Test");
        req.setPin(RAW_PIN);
        return req;
    }

    // ── Unit: business logic ──────────────────────────────────────────────────

    @Test
    void deposit_addsCorrectPesewas() {
        when(accountRepository.findByIdWithLock(accountId)).thenReturn(Optional.of(account));
        when(accountRepository.save(any(Account.class))).thenReturn(account);
        when(transactionRepository.save(any(Transaction.class))).thenReturn(mock(Transaction.class));

        realCommandHandler.handle(new DepositCommand(accountId, depositRequest("2.00"), ctx(), null));

        assertThat(account.getBalance()).isEqualTo(1200L);
    }

    @Test
    void withdraw_subtractsCorrectPesewas() {
        when(accountRepository.findByIdWithLock(accountId)).thenReturn(Optional.of(account));
        when(accountRepository.save(any(Account.class))).thenReturn(account);
        when(transactionRepository.save(any(Transaction.class))).thenReturn(mock(Transaction.class));

        realCommandHandler.handle(new WithdrawCommand(accountId, withdrawalRequest("3.00"), ctx(), null));

        assertThat(account.getBalance()).isEqualTo(700L);
    }

    @Test
    void response_balanceIsInMajorUnits() {
        when(accountRepository.findByIdWithLock(accountId)).thenReturn(Optional.of(account));
        when(accountRepository.save(any(Account.class))).thenReturn(account);
        when(transactionRepository.save(any(Transaction.class))).thenReturn(mock(Transaction.class));

        AccountResponse response = realCommandHandler.handle(
                new DepositCommand(accountId, depositRequest("0.50"), ctx(), null));

        assertThat(response.getBalance()).isEqualByComparingTo(new BigDecimal("10.50"));
        assertThat(response.getCurrency()).isEqualTo("GHS");
    }

    @Test
    void withdraw_insufficientFunds_throwsException() {
        when(accountRepository.findByIdWithLock(accountId)).thenReturn(Optional.of(account));

        assertThatThrownBy(() -> realCommandHandler.handle(
                new WithdrawCommand(accountId, withdrawalRequest("50.00"), ctx(), null)))
                .isInstanceOf(InsufficientFundsException.class)
                .hasMessage("Insufficient funds");
    }

    @Test
    void deposit_closedAccount_throwsException() {
        account.setStatus(AccountStatus.CLOSED);
        when(accountRepository.findByIdWithLock(accountId)).thenReturn(Optional.of(account));

        assertThatThrownBy(() -> realCommandHandler.handle(
                new DepositCommand(accountId, depositRequest("1.00"), ctx(), null)))
                .isInstanceOf(AccountClosedException.class);
    }

    @Test
    void transfer_movesBalancesBetweenAccounts() {
        UUID toAccountId = UUID.randomUUID();
        Account toAccount = Account.builder()
                .id(toAccountId).accountNumber("ACC999")
                .accountType(AccountType.SAVINGS).balance(5000L)
                .currency("GHS").status(AccountStatus.ACTIVE)
                .customer(Customer.builder().email("recipient@example.com").build())
                .version(0L).build();

        when(accountRepository.findByAccountNumber("ACC999")).thenReturn(Optional.of(toAccount));
        when(accountRepository.findByIdWithLock(accountId)).thenReturn(Optional.of(account));
        when(accountRepository.findByIdWithLock(toAccountId)).thenReturn(Optional.of(toAccount));
        when(accountRepository.save(any(Account.class))).thenAnswer(inv -> inv.getArgument(0));
        when(transactionRepository.save(any(Transaction.class))).thenReturn(mock(Transaction.class));

        realCommandHandler.handle(new TransferCommand(accountId, transferRequest("ACC999", "3.00"), ctx(), null));

        assertThat(account.getBalance()).isEqualTo(700L);
        assertThat(toAccount.getBalance()).isEqualTo(5300L);
    }

    @Test
    void transfer_toSameAccount_throwsException() {
        when(accountRepository.findByAccountNumber("ACC123")).thenReturn(Optional.of(account));

        assertThatThrownBy(() -> realCommandHandler.handle(
                new TransferCommand(accountId, transferRequest("ACC123", "1.00"), ctx(), null)))
                .isInstanceOf(InvalidOperationException.class)
                .hasMessageContaining("same account");
    }

    @Test
    void transfer_crossCurrency_throwsException() {
        UUID toAccountId = UUID.randomUUID();
        Account usdAccount = Account.builder()
                .id(toAccountId).accountNumber("ACC999")
                .currency("USD").status(AccountStatus.ACTIVE)
                .customer(Customer.builder().email("recipient@example.com").build())
                .balance(5000L).version(0L).build();

        UUID lowId  = accountId.compareTo(toAccountId) < 0 ? accountId  : toAccountId;
        UUID highId = accountId.compareTo(toAccountId) < 0 ? toAccountId : accountId;

        when(accountRepository.findByAccountNumber("ACC999")).thenReturn(Optional.of(usdAccount));
        when(accountRepository.findByIdWithLock(lowId))
                .thenReturn(Optional.of(accountId.equals(lowId) ? account : usdAccount));
        when(accountRepository.findByIdWithLock(highId))
                .thenReturn(Optional.of(accountId.equals(highId) ? account : usdAccount));

        assertThatThrownBy(() -> realCommandHandler.handle(
                new TransferCommand(accountId, transferRequest("ACC999", "1.00"), ctx(), null)))
                .isInstanceOf(InvalidOperationException.class)
                .hasMessageContaining("Cross-currency");
    }

    // ── Service layer ─────────────────────────────────────────────────────────

    @Test
    void createAccount_success() {
        CreateAccountRequest request = new CreateAccountRequest();
        request.setAccountType(AccountType.SAVINGS);
        request.setInitialDeposit(new BigDecimal("5.00"));
        request.setCurrency("GHS");

        when(customerRepository.findByEmail(CUSTOMER_EMAIL)).thenReturn(Optional.of(customer));
        when(accountRepository.existsByAccountNumber(anyString())).thenReturn(false);
        when(accountRepository.save(any(Account.class))).thenReturn(account);
        when(transactionRepository.save(any(Transaction.class))).thenReturn(mock(Transaction.class));
        when(accountMapper.toAccountResponse(any())).thenReturn(mock(AccountResponse.class));

        AccountResponse response = accountService.createAccount(request, ctx());

        assertThat(response).isNotNull();
        verify(accountRepository).save(any(Account.class));
    }

    @Test
    void createAccount_customerNotFound_throwsException() {
        when(customerRepository.findByEmail(CUSTOMER_EMAIL)).thenReturn(Optional.empty());

        CreateAccountRequest request = new CreateAccountRequest();
        request.setAccountType(AccountType.SAVINGS);
        request.setInitialDeposit(new BigDecimal("5.00"));

        assertThatThrownBy(() -> accountService.createAccount(request, ctx()))
                .isInstanceOf(CustomerNotFoundException.class);
        verify(accountRepository, never()).save(any());
    }

    @Test
    void getAccount_success() {
        when(accountRepository.findByIdWithCustomer(accountId)).thenReturn(Optional.of(account));
        when(accountMapper.toAccountResponse(account)).thenReturn(mock(AccountResponse.class));

        AccountResponse response = accountService.getAccount(accountId, ctx());

        assertThat(response).isNotNull();
    }

    @Test
    void getAccount_unauthorizedAccess_throwsException() {
        when(accountRepository.findByIdWithCustomer(accountId)).thenReturn(Optional.of(account));

        assertThatThrownBy(() -> accountService.getAccount(accountId, ServiceContext.of("other@example.com")))
                .isInstanceOf(UnauthorizedAccountAccessException.class);
    }

    @Test
    @SuppressWarnings("unchecked")
    void getAccounts_returnsCustomerAccounts() {
        when(customerRepository.findByEmail(CUSTOMER_EMAIL)).thenReturn(Optional.of(customer));
        when(accountRepository.findAll(any(Specification.class))).thenReturn(List.of(account));
        when(accountMapper.toAccountResponse(account)).thenReturn(mock(AccountResponse.class));

        List<AccountResponse> accounts = accountService.getAccounts(ctx());

        assertThat(accounts).hasSize(1);
    }

    @Test
    void closeAccount_success() {
        account.setBalance(0L);
        when(accountRepository.findByIdWithLock(accountId)).thenReturn(Optional.of(account));
        when(accountRepository.save(any(Account.class))).thenReturn(account);
        when(accountMapper.toAccountResponse(any())).thenReturn(mock(AccountResponse.class));

        accountService.closeAccount(accountId, ctx());

        assertThat(account.getStatus()).isEqualTo(AccountStatus.CLOSED);
    }

    @Test
    void closeAccount_nonZeroBalance_throwsException() {
        when(accountRepository.findByIdWithLock(accountId)).thenReturn(Optional.of(account));

        assertThatThrownBy(() -> accountService.closeAccount(accountId, ctx()))
                .isInstanceOf(InvalidOperationException.class)
                .hasMessageContaining("balance must be zero");
    }

    @Test
    void closeAccount_alreadyClosed_throwsException() {
        account.setBalance(0L);
        account.setStatus(AccountStatus.CLOSED);
        when(accountRepository.findByIdWithLock(accountId)).thenReturn(Optional.of(account));

        assertThatThrownBy(() -> accountService.closeAccount(accountId, ctx()))
                .isInstanceOf(InvalidOperationException.class)
                .hasMessageContaining("already closed");
    }

    @Test
    void setTransactionPin_success() {
        SetPinRequest request = new SetPinRequest();
        request.setPin("1234");
        request.setConfirmPin("1234");
        when(customerRepository.findByEmail(CUSTOMER_EMAIL)).thenReturn(Optional.of(customer));
        when(passwordEncoder.encode("1234")).thenReturn("encoded-pin");
        when(customerRepository.save(any(Customer.class))).thenReturn(customer);

        accountService.setTransactionPin(request, ctx());

        verify(customerRepository).save(any(Customer.class));
    }

    @Test
    void setTransactionPin_pinMismatch_throwsException() {
        SetPinRequest request = new SetPinRequest();
        request.setPin("1234");
        request.setConfirmPin("9999");

        assertThatThrownBy(() -> accountService.setTransactionPin(request, ctx()))
                .isInstanceOf(InvalidOperationException.class);
        verify(customerRepository, never()).save(any());
    }

    // ── Idempotency ───────────────────────────────────────────────────────────

    @Test
    void deposit_withIdempotencyKey_skipsOnCacheHit() {
        String key = "idem-key-123";
        when(idempotencyCache.isProcessed(key, CUSTOMER_EMAIL)).thenReturn(true);
        when(accountRepository.findById(accountId)).thenReturn(Optional.of(account));

        realCommandHandler.handle(new DepositCommand(accountId, depositRequest("2.00"), ctx(), key));

        verify(accountRepository, never()).findByIdWithLock(any());
        verify(transactionRepository, never()).save(any());
    }

    @Test
    void withdraw_withIdempotencyKey_skipsOnCacheHit() {
        String key = "idem-key-456";
        when(idempotencyCache.isProcessed(key, CUSTOMER_EMAIL)).thenReturn(true);
        when(accountRepository.findById(accountId)).thenReturn(Optional.of(account));

        realCommandHandler.handle(new WithdrawCommand(accountId, withdrawalRequest("2.00"), ctx(), key));

        verify(accountRepository, never()).findByIdWithLock(any());
        verify(transactionRepository, never()).save(any());
    }

    @Test
    void deposit_withIdempotencyKey_processesOnDbMiss() {
        String key = "idem-key-789";
        when(idempotencyCache.isProcessed(key, CUSTOMER_EMAIL)).thenReturn(false);
        when(accountRepository.findByIdWithLock(accountId)).thenReturn(Optional.of(account));
        when(accountRepository.save(any(Account.class))).thenReturn(account);
        when(transactionRepository.save(any(Transaction.class))).thenReturn(mock(Transaction.class));

        realCommandHandler.handle(new DepositCommand(accountId, depositRequest("2.00"), ctx(), key));

        assertThat(account.getBalance()).isEqualTo(1200L);
        verify(idempotencyCache).markProcessed(key, CUSTOMER_EMAIL);
    }
}
