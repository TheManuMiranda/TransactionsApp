package com.integration.transactions.dto;

import com.integration.transactions.model.TransactionType;
import com.integration.transactions.model.TransactionStatus;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.time.LocalDateTime;

public record UpdateTransactionRequest(
        @NotNull TransactionType transactionType,
        @NotBlank String sourceSystem,
        @NotNull TransactionStatus status,
        @NotNull LocalDateTime receivedAt,
        @NotBlank String payload) {
}
