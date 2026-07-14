package com.integration.transactions.model;

public enum TransactionEventType {
    RECEIVED,
    UPDATED,
    PROCESSING_STARTED,
    PROCESSING_COMPLETED,
    PROCESSING_FAILED,
    RETRY_REQUESTED,
    RETRY_ATTEMPTED,
    MAX_RETRIES_REACHED
}
