package com.integration.transactions.repo;

import com.integration.transactions.model.TransactionEvent;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface TransactionEventRepository extends JpaRepository<TransactionEvent, Long> {
    List<TransactionEvent> findByTransactionIdOrderByOccurredAtAscIdAsc(Long transactionId);

    void deleteByTransactionId(Long transactionId);
}
