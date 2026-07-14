package com.integration.transactions.repo;

import com.integration.transactions.model.Transaction;
import com.integration.transactions.model.TransactionType;
import com.integration.transactions.model.TransactionStatus;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

@DataJpaTest
class TransactionRepositoryTest {
    @Autowired private TransactionRepository repository;

    @Test
    void findsTransactionByExternalTransactionId() {
        repository.save(Transaction.builder().externalTransactionId("EXT-1").transactionType(TransactionType.PAYMENT)
                .sourceSystem("ERP").status(TransactionStatus.RECEIVED).receivedAt(LocalDateTime.now()).payload("{}").build());

        assertThat(repository.findByExternalTransactionId("EXT-1")).isPresent();
    }
}
