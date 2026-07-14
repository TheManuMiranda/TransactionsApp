package com.integration.transactions.service;

import com.integration.transactions.dto.CreateTransactionRequest;
import com.integration.transactions.dto.PageResponse;
import com.integration.transactions.dto.TransactionDetailResponse;
import com.integration.transactions.dto.TransactionEventResponse;
import com.integration.transactions.dto.TransactionResponse;
import com.integration.transactions.dto.UpdateTransactionRequest;
import com.integration.transactions.exception.ResourceNotFoundException;
import com.integration.transactions.exception.InvalidTransactionStateException;
import com.integration.transactions.model.Transaction;
import com.integration.transactions.model.TransactionEvent;
import com.integration.transactions.model.TransactionEventType;
import com.integration.transactions.model.TransactionStatus;
import com.integration.transactions.model.TransactionType;
import com.integration.transactions.repo.TransactionEventRepository;
import com.integration.transactions.repo.TransactionRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

@Service
@Transactional(readOnly = true)
public class TransactionService {
    private final TransactionRepository transactionRepository;
    private final TransactionEventRepository transactionEventRepository;
    @Value("${transaction.max-retries}")
    private int MAX_RETRIES;

    public TransactionService(TransactionRepository transactionRepository, TransactionEventRepository transactionEventRepository) {
        this.transactionRepository = transactionRepository;
        this.transactionEventRepository = transactionEventRepository;
    }

    public PageResponse<TransactionResponse> findAll(TransactionStatus status, TransactionType transactionType, String sourceSystem,
            LocalDateTime from, LocalDateTime to, int page, int size, String sort, String direction) {
        if (from != null && to != null && from.isAfter(to)) throw new IllegalArgumentException("'from' must be before or equal to 'to'");
        if (page < 0) throw new IllegalArgumentException("'page' must be greater than or equal to 0");
        if (size <= 0 || size > 100) throw new IllegalArgumentException("'size' must be between 1 and 100");
        Sort.Direction sortDirection = Sort.Direction.fromString(direction);
        Specification<Transaction> filter = Specification.allOf(hasStatus(status), hasTransactionType(transactionType), hasSourceSystem(sourceSystem), receivedFrom(from), receivedTo(to));
        Pageable pageable = PageRequest.of(page, size, Sort.by(sortDirection, sort));
        Page<Transaction> transactions = transactionRepository.findAll(filter, pageable);
        return PageResponse.from(transactions, this::toResponse);
    }

    public TransactionDetailResponse findById(Long id) {
        Transaction transaction = getEntity(id);
        List<TransactionEventResponse> events = transactionEventRepository.findByTransactionIdOrderByOccurredAtAscIdAsc(id).stream()
                .map(this::toEventResponse).toList();
        return toDetailResponse(transaction, events);
    }

    @Transactional
    public CreateResult create(CreateTransactionRequest request) {
        return transactionRepository.findByExternalTransactionId(request.externalTransactionId())
                .map(value -> new CreateResult(toResponse(value), false)).orElseGet(() -> saveNew(request));
    }

    @Transactional
    public TransactionResponse update(Long id, UpdateTransactionRequest request) {
        Transaction transaction = getEntity(id);
        transaction.setTransactionType(request.transactionType());
        transaction.setSourceSystem(request.sourceSystem());
        transaction.setStatus(request.status());
        transaction.setReceivedAt(request.receivedAt());
        transaction.setPayload(request.payload());
        Transaction updated = transactionRepository.save(transaction);
        saveEvent(updated, TransactionEventType.UPDATED, "Transaction updated");
        return toResponse(updated);
    }

    /*@Transactional
    public TransactionDetailResponse process(Long id) {
        Transaction transaction = getEntity(id);
        if (transaction.getStatus() != TransactionStatus.RECEIVED) {
            throw new InvalidTransactionStateException("Transaction " + id + " cannot be processed from status " + transaction.getStatus());
        }

        transaction.setStatus(TransactionStatus.PROCESSING);
        transactionRepository.save(transaction);
        saveEvent(transaction, TransactionEventType.PROCESSING_STARTED, "Transaction processing started");

        transaction.setLastProcessedAt(LocalDateTime.now());
        if (transaction.getPayload().matches("(?s).*\\\"simulateFailure\\\"\\s*:\\s*true.*")) {
            transaction.setStatus(TransactionStatus.FAILED);
            transaction.setErrorMessage("Transaction processing failed because simulateFailure is true");
            saveEvent(transactionRepository.save(transaction), TransactionEventType.PROCESSING_FAILED, transaction.getErrorMessage());
        } else {
            transaction.setStatus(TransactionStatus.PROCESSED);
            transaction.setErrorMessage(null);
            saveEvent(transactionRepository.save(transaction), TransactionEventType.PROCESSING_COMPLETED, "Transaction processing completed");
        }
        return findById(id);
    }*/

    @Transactional
    public TransactionDetailResponse process(Long id) {

        Transaction transaction = getEntity(id);

        validateCanProcess(transaction);

        executeProcessing(transaction);

        return findById(id);
    }

    @Transactional
    public TransactionDetailResponse retry(Long id) {

        Transaction transaction = getEntity(id);

        validateCanRetry(transaction);

        transaction.setRetryCount(transaction.getRetryCount() + 1);

        transaction.setStatus(TransactionStatus.RETRY_PENDING);

        transaction.setErrorMessage(null);

        transactionRepository.save(transaction);

        saveEvent(
                transaction,
                TransactionEventType.RETRY_REQUESTED,
                "Retry #" + transaction.getRetryCount() + " requested"
        );

        executeProcessing(transaction);

        return findById(id);
    }

    @Transactional
    public void delete(Long id) {
        Transaction transaction = getEntity(id);
        transactionEventRepository.deleteByTransactionId(id);
        transactionRepository.delete(transaction);
    }

    private void validateCanProcess(Transaction transaction) {

        if (transaction.getStatus() != TransactionStatus.RECEIVED &&
                transaction.getStatus() != TransactionStatus.RETRY_PENDING) {

            throw new InvalidTransactionStateException(
                    "Transaction " + transaction.getId() +
                            " cannot be processed from status " +
                            transaction.getStatus()
            );
        }
    }

    private void validateCanRetry(Transaction transaction) {

        if (transaction.getStatus() != TransactionStatus.FAILED &&
                transaction.getStatus() != TransactionStatus.RETRY_PENDING) {

            throw new InvalidTransactionStateException(
                    "Transaction " + transaction.getId() +
                            " cannot be retried from status " +
                            transaction.getStatus()
            );
        }

        if (transaction.getRetryCount() >= MAX_RETRIES) {

            saveEvent(
                    transaction,
                    TransactionEventType.MAX_RETRIES_REACHED,
                    "Maximum retry attempts reached"
            );

            throw new InvalidTransactionStateException(
                    "Maximum retry attempts reached."
            );
        }
    }

    private void executeProcessing(Transaction transaction) {

        transaction.setStatus(TransactionStatus.PROCESSING);

        transactionRepository.save(transaction);

        saveEvent(
                transaction,
                TransactionEventType.PROCESSING_STARTED,
                "Transaction processing started"
        );

        transaction.setLastProcessedAt(LocalDateTime.now());

        boolean simulateFailure =
                transaction.getPayload()
                        .matches("(?s).*\\\"simulateFailure\\\"\\s*:\\s*true.*");

        if (simulateFailure) {

            markAsFailed(
                    transaction,
                    "Transaction processing failed because simulateFailure is true"
            );

        } else {

            markAsProcessed(transaction);

        }
    }

    private void markAsFailed(
            Transaction transaction,
            String errorMessage) {

        transaction.setStatus(TransactionStatus.FAILED);

        transaction.setErrorMessage(errorMessage);

        transactionRepository.save(transaction);

        saveEvent(
                transaction,
                TransactionEventType.PROCESSING_FAILED,
                errorMessage
        );
    }

    private void markAsProcessed(Transaction transaction) {

        transaction.setStatus(TransactionStatus.PROCESSED);

        transaction.setErrorMessage(null);

        transactionRepository.save(transaction);

        saveEvent(
                transaction,
                TransactionEventType.PROCESSING_COMPLETED,
                "Transaction processing completed"
        );
    }

    private CreateResult saveNew(CreateTransactionRequest request) {
        Transaction transaction = Transaction.builder().externalTransactionId(request.externalTransactionId()).transactionType(request.transactionType())
                .sourceSystem(request.sourceSystem()).status(TransactionStatus.RECEIVED).retryCount(0).receivedAt(request.receivedAt()).payload(request.payload()).build();
        try {
            Transaction saved = transactionRepository.saveAndFlush(transaction);
            saveEvent(saved, TransactionEventType.RECEIVED, "Transaction received");
            return new CreateResult(toResponse(saved), true);
        } catch (DataIntegrityViolationException exception) {
            Transaction existing = transactionRepository.findByExternalTransactionId(request.externalTransactionId()).orElseThrow(() -> exception);
            return new CreateResult(toResponse(existing), false);
        }
    }

    private Transaction getEntity(Long id) { return transactionRepository.findById(id).orElseThrow(() -> new ResourceNotFoundException("Transaction " + id + " was not found")); }
    private TransactionResponse toResponse(Transaction t) { return new TransactionResponse(t.getId(), t.getExternalTransactionId(), t.getTransactionType(), t.getSourceSystem(), t.getStatus(), t.getReceivedAt(), t.getPayload()); }
    private TransactionDetailResponse toDetailResponse(Transaction transaction, List<TransactionEventResponse> events) {
        return new TransactionDetailResponse(transaction.getId(), transaction.getExternalTransactionId(), transaction.getTransactionType(),
                transaction.getSourceSystem(), transaction.getStatus(), transaction.getErrorMessage(), transaction.getRetryCount(),
                transaction.getLastProcessedAt(), transaction.getReceivedAt(), transaction.getPayload(), events);
    }
    private TransactionEventResponse toEventResponse(TransactionEvent event) { return new TransactionEventResponse(event.getId(), event.getStatus(), event.getEventType(), event.getMessage(), event.getOccurredAt(), event.getRetryAttempt()); }
    private void saveEvent(Transaction transaction, TransactionEventType eventType, String message) {
        transactionEventRepository.save(TransactionEvent.builder().transaction(transaction).status(transaction.getStatus()).eventType(eventType)
                .message(message).occurredAt(LocalDateTime.now()).retryAttempt(transaction.getRetryCount()).build());
    }
    private Specification<Transaction> hasStatus(TransactionStatus value) { return value == null ? null : (root, query, cb) -> cb.equal(root.get("status"), value); }
    private Specification<Transaction> hasTransactionType(TransactionType value) { return value == null ? null : (root, query, cb) -> cb.equal(root.get("transactionType"), value); }
    private Specification<Transaction> hasSourceSystem(String value) { return value == null ? null : (root, query, cb) -> cb.equal(root.get("sourceSystem"), value); }
    private Specification<Transaction> receivedFrom(LocalDateTime value) { return value == null ? null : (root, query, cb) -> cb.greaterThanOrEqualTo(root.get("receivedAt"), value); }
    private Specification<Transaction> receivedTo(LocalDateTime value) { return value == null ? null : (root, query, cb) -> cb.lessThanOrEqualTo(root.get("receivedAt"), value); }

    public record CreateResult(TransactionResponse transaction, boolean created) { }
}
