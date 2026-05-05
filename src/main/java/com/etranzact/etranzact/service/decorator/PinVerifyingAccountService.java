package com.etranzact.etranzact.service.decorator;

import com.etranzact.etranzact.dto.request.CreateAccountRequest;
import com.etranzact.etranzact.dto.request.DepositRequest;
import com.etranzact.etranzact.dto.request.SetPinRequest;
import com.etranzact.etranzact.dto.request.TransferRequest;
import com.etranzact.etranzact.dto.request.WithdrawalRequest;
import com.etranzact.etranzact.dto.response.AccountResponse;
import com.etranzact.etranzact.dto.response.TransactionResponse;
import com.etranzact.etranzact.exception.CustomerNotFoundException;
import com.etranzact.etranzact.exception.InvalidPinException;
import com.etranzact.etranzact.repository.CustomerRepository;
import com.etranzact.etranzact.service.AccountService;
import com.etranzact.etranzact.service.ServiceContext;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Primary;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.UUID;

@Primary
@Service
public class PinVerifyingAccountService implements AccountService {

    private final AccountService delegate;
    private final CustomerRepository customerRepository;
    private final PasswordEncoder passwordEncoder;

    public PinVerifyingAccountService(
            @Qualifier("coreAccountService") AccountService delegate,
            CustomerRepository customerRepository,
            PasswordEncoder passwordEncoder) {
        this.delegate = delegate;
        this.customerRepository = customerRepository;
        this.passwordEncoder = passwordEncoder;
    }

    @Override
    public AccountResponse deposit(UUID accountId, DepositRequest request, ServiceContext context, String idempotencyKey) {
        verifyPin(context.userEmail(), request.getPin());
        return delegate.deposit(accountId, request, context, idempotencyKey);
    }

    @Override
    public AccountResponse withdraw(UUID accountId, WithdrawalRequest request, ServiceContext context, String idempotencyKey) {
        verifyPin(context.userEmail(), request.getPin());
        return delegate.withdraw(accountId, request, context, idempotencyKey);
    }

    @Override
    public AccountResponse transfer(UUID fromAccountId, TransferRequest request, ServiceContext context, String idempotencyKey) {
        verifyPin(context.userEmail(), request.getPin());
        return delegate.transfer(fromAccountId, request, context, idempotencyKey);
    }

    @Override
    public AccountResponse createAccount(CreateAccountRequest request, ServiceContext context) {
        return delegate.createAccount(request, context);
    }

    @Override
    public List<AccountResponse> getAccounts(ServiceContext context) {
        return delegate.getAccounts(context);
    }

    @Override
    public AccountResponse getAccount(UUID accountId, ServiceContext context) {
        return delegate.getAccount(accountId, context);
    }

    @Override
    public AccountResponse closeAccount(UUID accountId, ServiceContext context) {
        return delegate.closeAccount(accountId, context);
    }

    @Override
    public Page<TransactionResponse> getTransactionHistory(UUID accountId, ServiceContext context, Pageable pageable) {
        return delegate.getTransactionHistory(accountId, context, pageable);
    }

    @Override
    public void setTransactionPin(SetPinRequest request, ServiceContext context) {
        delegate.setTransactionPin(request, context);
    }

    private void verifyPin(String userEmail, String rawPin) {
        var customer = customerRepository.findByEmail(userEmail)
                .orElseThrow(() -> new CustomerNotFoundException(userEmail));
        if (customer.getTransactionPin() == null) {
            throw new InvalidPinException();
        }
        if (!passwordEncoder.matches(rawPin, customer.getTransactionPin())) {
            throw new InvalidPinException();
        }
    }
}
