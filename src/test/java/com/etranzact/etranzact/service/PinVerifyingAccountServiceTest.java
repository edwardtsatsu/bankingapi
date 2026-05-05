package com.etranzact.etranzact.service;

import com.etranzact.etranzact.domain.entity.Customer;
import com.etranzact.etranzact.dto.request.CreateAccountRequest;
import com.etranzact.etranzact.dto.request.DepositRequest;
import com.etranzact.etranzact.dto.request.TransferRequest;
import com.etranzact.etranzact.dto.request.WithdrawalRequest;
import com.etranzact.etranzact.dto.response.AccountResponse;
import com.etranzact.etranzact.exception.InvalidPinException;
import com.etranzact.etranzact.repository.CustomerRepository;
import com.etranzact.etranzact.service.decorator.PinVerifyingAccountService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class PinVerifyingAccountServiceTest {

    @Mock private AccountService delegate;
    @Mock private CustomerRepository customerRepository;
    @Mock private PasswordEncoder passwordEncoder;

    private PinVerifyingAccountService service;

    private static final String EMAIL = "user@example.com";
    private static final String RAW_PIN = "1234";
    private static final String HASHED_PIN = "$2a$hashed";
    private static final UUID ACCOUNT_ID = UUID.randomUUID();

    private Customer customer;

    @BeforeEach
    void setUp() {
        service = new PinVerifyingAccountService(delegate, customerRepository, passwordEncoder);
        customer = Customer.builder()
                .id(UUID.randomUUID()).email(EMAIL)
                .transactionPin(HASHED_PIN).build();
    }

    // ── Deposit ───────────────────────────────────────────────────────────────

    @Test
    void deposit_validPin_delegates() {
        when(customerRepository.findByEmail(EMAIL)).thenReturn(Optional.of(customer));
        when(passwordEncoder.matches(RAW_PIN, HASHED_PIN)).thenReturn(true);
        when(delegate.deposit(any(), any(), any(), any())).thenReturn(mock(AccountResponse.class));

        service.deposit(ACCOUNT_ID, depositRequest(), ServiceContext.of(EMAIL), null);

        verify(delegate).deposit(any(), any(), any(), any());
    }

    @Test
    void deposit_invalidPin_throwsException() {
        when(customerRepository.findByEmail(EMAIL)).thenReturn(Optional.of(customer));
        when(passwordEncoder.matches(RAW_PIN, HASHED_PIN)).thenReturn(false);

        assertThatThrownBy(() -> service.deposit(ACCOUNT_ID, depositRequest(), ServiceContext.of(EMAIL), null))
                .isInstanceOf(InvalidPinException.class);
        verify(delegate, never()).deposit(any(), any(), any(), any());
    }

    @Test
    void deposit_noPinSet_throwsException() {
        customer.setTransactionPin(null);
        when(customerRepository.findByEmail(EMAIL)).thenReturn(Optional.of(customer));

        assertThatThrownBy(() -> service.deposit(ACCOUNT_ID, depositRequest(), ServiceContext.of(EMAIL), null))
                .isInstanceOf(InvalidPinException.class);
        verify(delegate, never()).deposit(any(), any(), any(), any());
    }

    // ── Withdraw ──────────────────────────────────────────────────────────────

    @Test
    void withdraw_validPin_delegates() {
        when(customerRepository.findByEmail(EMAIL)).thenReturn(Optional.of(customer));
        when(passwordEncoder.matches(RAW_PIN, HASHED_PIN)).thenReturn(true);
        when(delegate.withdraw(any(), any(), any(), any())).thenReturn(mock(AccountResponse.class));

        service.withdraw(ACCOUNT_ID, withdrawalRequest(), ServiceContext.of(EMAIL), null);

        verify(delegate).withdraw(any(), any(), any(), any());
    }

    @Test
    void withdraw_invalidPin_throwsException() {
        when(customerRepository.findByEmail(EMAIL)).thenReturn(Optional.of(customer));
        when(passwordEncoder.matches(RAW_PIN, HASHED_PIN)).thenReturn(false);

        assertThatThrownBy(() -> service.withdraw(ACCOUNT_ID, withdrawalRequest(), ServiceContext.of(EMAIL), null))
                .isInstanceOf(InvalidPinException.class);
        verify(delegate, never()).withdraw(any(), any(), any(), any());
    }

    // ── Transfer ──────────────────────────────────────────────────────────────

    @Test
    void transfer_validPin_delegates() {
        when(customerRepository.findByEmail(EMAIL)).thenReturn(Optional.of(customer));
        when(passwordEncoder.matches(RAW_PIN, HASHED_PIN)).thenReturn(true);
        when(delegate.transfer(any(), any(), any(), any())).thenReturn(mock(AccountResponse.class));

        service.transfer(ACCOUNT_ID, transferRequest(), ServiceContext.of(EMAIL), null);

        verify(delegate).transfer(any(), any(), any(), any());
    }

    // ── PIN-free operations ───────────────────────────────────────────────────

    @Test
    void createAccount_doesNotVerifyPin() {
        when(delegate.createAccount(any(), any())).thenReturn(mock(AccountResponse.class));

        service.createAccount(new CreateAccountRequest(), ServiceContext.of(EMAIL));

        verify(customerRepository, never()).findByEmail(any());
    }

    @Test
    void getAccount_doesNotVerifyPin() {
        when(delegate.getAccount(any(), any())).thenReturn(mock(AccountResponse.class));

        service.getAccount(ACCOUNT_ID, ServiceContext.of(EMAIL));

        verify(customerRepository, never()).findByEmail(any());
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

    private DepositRequest depositRequest() {
        DepositRequest req = new DepositRequest();
        req.setAmount(new BigDecimal("10.00"));
        req.setDescription("Test");
        req.setPin(RAW_PIN);
        return req;
    }

    private WithdrawalRequest withdrawalRequest() {
        WithdrawalRequest req = new WithdrawalRequest();
        req.setAmount(new BigDecimal("10.00"));
        req.setDescription("Test");
        req.setPin(RAW_PIN);
        return req;
    }

    private TransferRequest transferRequest() {
        TransferRequest req = new TransferRequest();
        req.setToAccountNumber("ACC999");
        req.setAmount(new BigDecimal("10.00"));
        req.setDescription("Test");
        req.setPin(RAW_PIN);
        return req;
    }
}
