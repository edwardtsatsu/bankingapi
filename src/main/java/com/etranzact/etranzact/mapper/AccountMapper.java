package com.etranzact.etranzact.mapper;

import com.etranzact.etranzact.domain.entity.Account;
import com.etranzact.etranzact.domain.entity.Transaction;
import com.etranzact.etranzact.dto.response.AccountResponse;
import com.etranzact.etranzact.dto.response.TransactionResponse;
import com.etranzact.etranzact.util.CurrencyUtils;
import org.springframework.stereotype.Component;

@Component
public class AccountMapper {

    public AccountResponse toAccountResponse(Account account) {
        return AccountResponse.builder()
                .id(account.getId())
                .accountNumber(account.getAccountNumber())
                .accountType(account.getAccountType())
                .balance(CurrencyUtils.toMajorUnits(account.getBalance(), account.getCurrency()))
                .currency(account.getCurrency())
                .status(account.getStatus())
                .createdAt(account.getCreatedAt())
                .build();
    }

    public TransactionResponse toTransactionResponse(Transaction tx) {
        return TransactionResponse.builder()
                .id(tx.getId())
                .type(tx.getType())
                .amount(CurrencyUtils.toMajorUnits(tx.getAmount(), tx.getCurrency()))
                .balanceAfter(CurrencyUtils.toMajorUnits(tx.getBalanceAfter(), tx.getCurrency()))
                .currency(tx.getCurrency())
                .reference(tx.getReference())
                .description(tx.getDescription())
                .createdAt(tx.getCreatedAt())
                .build();
    }
}
