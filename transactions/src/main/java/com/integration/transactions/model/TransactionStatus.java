package com.integration.transactions.model;

public enum TransactionStatus {
    RECEIVED,
    PROCESSING,
    PROCESSED,
    FAILED,
    RETRY_PENDING
}
