package com.etranzact.etranzact.audit;

public record AuditEventPayload(
        String actorEmail,
        String action,
        String entityType,
        String entityId,
        String details,
        String ipAddress
) {}
