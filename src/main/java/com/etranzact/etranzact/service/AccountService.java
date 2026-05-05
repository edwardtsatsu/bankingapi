package com.etranzact.etranzact.service;

import com.etranzact.etranzact.dto.request.CreateAccountRequest;
import com.etranzact.etranzact.dto.request.DepositRequest;
import com.etranzact.etranzact.dto.request.SetPinRequest;
import com.etranzact.etranzact.dto.request.TransferRequest;
import com.etranzact.etranzact.dto.request.WithdrawalRequest;
import com.etranzact.etranzact.dto.response.AccountResponse;
import com.etranzact.etranzact.dto.response.TransactionResponse;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.List;
import java.util.UUID;

public interface AccountService {
    AccountResponse createAccount(CreateAccountRequest request, ServiceContext context);
    List<AccountResponse> getAccounts(ServiceContext context);
    AccountResponse getAccount(UUID accountId, ServiceContext context);
    AccountResponse deposit(UUID accountId, DepositRequest request, ServiceContext context, String idempotencyKey);
    AccountResponse withdraw(UUID accountId, WithdrawalRequest request, ServiceContext context, String idempotencyKey);
    AccountResponse transfer(UUID fromAccountId, TransferRequest request, ServiceContext context, String idempotencyKey);
    AccountResponse closeAccount(UUID accountId, ServiceContext context);
    Page<TransactionResponse> getTransactionHistory(UUID accountId, ServiceContext context, Pageable pageable);
    void setTransactionPin(SetPinRequest request, ServiceContext context);
}
