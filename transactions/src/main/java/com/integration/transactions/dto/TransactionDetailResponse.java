package com.integration.transactions.dto;

import com.integration.transactions.model.TransactionStatus;
import com.integration.transactions.model.TransactionType;

import java.time.LocalDateTime;
import java.util.List;

public record TransactionDetailResponse(
        Long id,
        String externalTransactionId,
        TransactionType transactionType,
        String sourceSystem,
        TransactionStatus status,
        String errorMessage,
        int retryCount,
        LocalDateTime lastProcessedAt,
        LocalDateTime receivedAt,
        String payload,
        List<TransactionEventResponse> events) {
}
