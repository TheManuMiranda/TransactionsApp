package com.integration.transactions.dto;

import com.integration.transactions.model.TransactionEventType;
import com.integration.transactions.model.TransactionStatus;

import java.time.LocalDateTime;

public record TransactionEventResponse(
        Long id,
        TransactionStatus status,
        TransactionEventType eventType,
        String message,
        LocalDateTime occurredAt,
        int retryAttempt) {
}
