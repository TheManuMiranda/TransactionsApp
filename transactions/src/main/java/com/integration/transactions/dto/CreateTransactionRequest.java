package com.integration.transactions.dto;

import com.integration.transactions.model.TransactionType;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.time.LocalDateTime;

public record CreateTransactionRequest(
        @NotBlank String externalTransactionId,
        @NotNull TransactionType transactionType,
        @NotBlank String sourceSystem,
        @NotNull LocalDateTime receivedAt,
        @NotBlank String payload) {
}
