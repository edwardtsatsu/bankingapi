package com.etranzact.etranzact.command;

import com.etranzact.etranzact.dto.request.TransferRequest;
import com.etranzact.etranzact.service.ServiceContext;

import java.util.UUID;

public record TransferCommand(
        UUID fromAccountId,
        TransferRequest request,
        ServiceContext context,
        String idempotencyKey
) {}
