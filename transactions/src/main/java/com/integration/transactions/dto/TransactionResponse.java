package com.integration.transactions.dto;

import com.integration.transactions.model.TransactionType;
import com.integration.transactions.model.TransactionStatus;

import java.time.LocalDateTime;

public record TransactionResponse(
        Long id,
        String externalTransactionId,
        TransactionType transactionType,
        String sourceSystem,
        TransactionStatus status,
        LocalDateTime receivedAt,
        String payload) {
}
