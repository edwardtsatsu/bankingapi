package com.etranzact.etranzact.command;

import com.etranzact.etranzact.dto.request.DepositRequest;
import com.etranzact.etranzact.service.ServiceContext;

import java.util.UUID;

public record DepositCommand(
        UUID accountId,
        DepositRequest request,
        ServiceContext context,
        String idempotencyKey
) {}
