package com.etranzact.etranzact.command;

import com.etranzact.etranzact.dto.request.WithdrawalRequest;
import com.etranzact.etranzact.service.ServiceContext;

import java.util.UUID;

public record WithdrawCommand(
        UUID accountId,
        WithdrawalRequest request,
        ServiceContext context,
        String idempotencyKey
) {}
