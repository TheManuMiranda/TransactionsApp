package com.integration.transactions.service;

import com.integration.transactions.dto.CreateTransactionRequest;
import com.integration.transactions.model.Transaction;
import com.integration.transactions.model.TransactionEvent;
import com.integration.transactions.model.TransactionEventType;
import com.integration.transactions.model.TransactionStatus;
import com.integration.transactions.model.TransactionType;
import com.integration.transactions.repo.TransactionEventRepository;
import com.integration.transactions.repo.TransactionRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;

import java.time.LocalDateTime;
import java.util.Optional;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class TransactionServiceTest {
    private final TransactionRepository repository = mock(TransactionRepository.class);
    private final TransactionEventRepository eventRepository = mock(TransactionEventRepository.class);
    private final TransactionService service = new TransactionService(repository, eventRepository);

    @Test
    void returnsExistingTransactionForDuplicateExternalId() {
        Transaction existing = transaction(7L, "EXT-1");
        when(repository.findByExternalTransactionId("EXT-1")).thenReturn(Optional.of(existing));

        TransactionService.CreateResult result = service.create(request("EXT-1"));

        assertThat(result.created()).isFalse();
        assertThat(result.transaction().id()).isEqualTo(7L);
        verify(repository, never()).saveAndFlush(any());
    }

    @Test
    void savesNewTransactionWhenExternalIdIsNew() {
        when(repository.findByExternalTransactionId("EXT-2")).thenReturn(Optional.empty());
        when(repository.saveAndFlush(any(Transaction.class))).thenAnswer(invocation -> {
            Transaction transaction = invocation.getArgument(0);
            transaction.setId(8L);
            return transaction;
        });

        TransactionService.CreateResult result = service.create(request("EXT-2"));

        assertThat(result.created()).isTrue();
        ArgumentCaptor<Transaction> captor = ArgumentCaptor.forClass(Transaction.class);
        verify(repository).saveAndFlush(captor.capture());
        assertThat(captor.getValue().getTransactionType()).isEqualTo(TransactionType.PAYMENT);
        assertThat(captor.getValue().getStatus()).isEqualTo(TransactionStatus.RECEIVED);
        ArgumentCaptor<TransactionEvent> eventCaptor = ArgumentCaptor.forClass(TransactionEvent.class);
        verify(eventRepository).save(eventCaptor.capture());
        assertThat(eventCaptor.getValue().getEventType()).isEqualTo(TransactionEventType.RECEIVED);
        assertThat(eventCaptor.getValue().getRetryAttempt()).isZero();
    }

    @Test
    void appliesFiltersPaginationAndSorting() {
        Transaction transaction = transaction(9L, "EXT-9");
        transaction.setReceivedAt(LocalDateTime.of(2026, 7, 12, 10, 0));
        when(repository.findAll(any(org.springframework.data.jpa.domain.Specification.class), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(transaction), org.springframework.data.domain.PageRequest.of(1, 10), 21));

        var result = service.findAll(TransactionStatus.RECEIVED, TransactionType.PAYMENT, "ERP", null, null,
                1, 10, "receivedAt", "ASC");

        ArgumentCaptor<Pageable> captor = ArgumentCaptor.forClass(Pageable.class);
        verify(repository).findAll(any(org.springframework.data.jpa.domain.Specification.class), captor.capture());
        assertThat(captor.getValue().getPageNumber()).isEqualTo(1);
        assertThat(captor.getValue().getPageSize()).isEqualTo(10);
        assertThat(captor.getValue().getSort().getOrderFor("receivedAt").getDirection()).isEqualTo(org.springframework.data.domain.Sort.Direction.ASC);
        assertThat(result.totalElements()).isEqualTo(21);
        assertThat(result.totalPages()).isEqualTo(3);
        assertThat(result.content()).extracting("id").containsExactly(9L);
    }

    @Test
    void processesReceivedTransactionSuccessfully() {
        Transaction transaction = transaction(1L, "EXT-PROCESS");
        transaction.setErrorMessage("Previous error");
        stubProcessableTransaction(transaction);

        var result = service.process(1L);

        assertThat(result.status()).isEqualTo(TransactionStatus.PROCESSED);
        assertThat(result.errorMessage()).isNull();
        assertThat(result.lastProcessedAt()).isNotNull();
        assertProcessEvents(TransactionEventType.PROCESSING_STARTED, TransactionEventType.PROCESSING_COMPLETED);
    }

    @Test
    void marksTransactionAsFailedWhenPayloadRequestsFailure() {
        Transaction transaction = transaction(1L, "EXT-FAIL");
        transaction.setPayload("{\"simulateFailure\": true}");
        stubProcessableTransaction(transaction);

        var result = service.process(1L);

        assertThat(result.status()).isEqualTo(TransactionStatus.FAILED);
        assertThat(result.errorMessage()).contains("simulateFailure");
        assertThat(result.lastProcessedAt()).isNotNull();
        assertProcessEvents(TransactionEventType.PROCESSING_STARTED, TransactionEventType.PROCESSING_FAILED);
    }

    @Test
    void rejectsProcessingFromAnyStateOtherThanReceivedOrRetryPending() {
        for (TransactionStatus status : List.of(TransactionStatus.PROCESSING, TransactionStatus.PROCESSED,
                TransactionStatus.FAILED)) {
            Transaction transaction = transaction(1L, "EXT-" + status);
            transaction.setStatus(status);
            when(repository.findById(1L)).thenReturn(Optional.of(transaction));

            org.assertj.core.api.Assertions.assertThatThrownBy(() -> service.process(1L))
                    .isInstanceOf(com.integration.transactions.exception.InvalidTransactionStateException.class)
                    .hasMessageContaining(status.name());
        }
        verify(eventRepository, never()).save(any());
    }

    @Test
    void processesTransactionWhenStatusIsRetryPending() {

        Transaction transaction = transaction(1L, "EXT-1");
        transaction.setStatus(TransactionStatus.RETRY_PENDING);

        when(repository.findById(1L))
                .thenReturn(Optional.of(transaction));

        when(repository.save(any(Transaction.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        when(eventRepository.findByTransactionIdOrderByOccurredAtAscIdAsc(1L))
                .thenReturn(List.of());

        service.process(1L);

        verify(repository, atLeastOnce()).save(any(Transaction.class));
        verify(eventRepository, atLeastOnce()).save(any(TransactionEvent.class));
    }

    private void stubProcessableTransaction(Transaction transaction) {
        when(repository.findById(1L)).thenReturn(Optional.of(transaction));
        when(repository.save(any(Transaction.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(eventRepository.findByTransactionIdOrderByOccurredAtAscIdAsc(1L)).thenReturn(List.of());
    }

    private void assertProcessEvents(TransactionEventType first, TransactionEventType second) {
        ArgumentCaptor<TransactionEvent> eventCaptor = ArgumentCaptor.forClass(TransactionEvent.class);
        verify(eventRepository, times(2)).save(eventCaptor.capture());
        assertThat(eventCaptor.getAllValues()).extracting(TransactionEvent::getEventType).containsExactly(first, second);
    }

    private CreateTransactionRequest request(String externalId) { return new CreateTransactionRequest(externalId, TransactionType.PAYMENT, "ERP", LocalDateTime.of(2026, 7, 10, 12, 0), "{}"); }
    private Transaction transaction(Long id, String externalId) { return Transaction.builder().id(id).externalTransactionId(externalId).transactionType(TransactionType.PAYMENT).sourceSystem("ERP").status(TransactionStatus.RECEIVED).receivedAt(LocalDateTime.now()).payload("{}").build(); }
}
