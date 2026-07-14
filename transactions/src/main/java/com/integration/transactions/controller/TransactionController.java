package com.integration.transactions.controller;

import com.integration.transactions.dto.CreateTransactionRequest;
import com.integration.transactions.dto.PageResponse;
import com.integration.transactions.dto.TransactionResponse;
import com.integration.transactions.dto.TransactionDetailResponse;
import com.integration.transactions.model.TransactionStatus;
import com.integration.transactions.dto.UpdateTransactionRequest;
import com.integration.transactions.model.TransactionType;
import com.integration.transactions.service.TransactionService;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.net.URI;
import java.time.LocalDateTime;

@RestController
@RequestMapping("/api/v1")
public class TransactionController {
    private final TransactionService transactionService;
    public TransactionController(TransactionService transactionService) { this.transactionService = transactionService; }

    @GetMapping("/transactions")
    public PageResponse<TransactionResponse> getAllTransactions(@RequestParam(required = false) TransactionStatus status,
            @RequestParam(required = false) TransactionType transactionType, @RequestParam(required = false) String sourceSystem,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime to,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size,
            @RequestParam(defaultValue = "receivedAt") String sort, @RequestParam(defaultValue = "DESC") String direction) {
        return transactionService.findAll(status, transactionType, sourceSystem, from, to, page, size, sort, direction);
    }

    @GetMapping("/transaction/{id}") public TransactionDetailResponse getTransactionById(@PathVariable Long id) { return transactionService.findById(id); }

    @PostMapping("/transactions/{id}/process")
    public TransactionDetailResponse processTransaction(@PathVariable Long id) {
        return transactionService.process(id);
    }

    @PostMapping("/transaction")
    public ResponseEntity<TransactionResponse> addTransaction(@Valid @RequestBody CreateTransactionRequest request) {
        TransactionService.CreateResult result = transactionService.create(request);
        return result.created() ? ResponseEntity.created(URI.create("/api/v1/transaction/" + result.transaction().id())).body(result.transaction()) : ResponseEntity.ok(result.transaction());
    }

    
    @PutMapping("/transaction/{id}") public TransactionResponse updateTransactionById(@PathVariable Long id, @Valid @RequestBody UpdateTransactionRequest request) { return transactionService.update(id, request); }
    @DeleteMapping("/transaction/{id}") public ResponseEntity<Void> deleteTransactionById(@PathVariable Long id) { transactionService.delete(id); return ResponseEntity.noContent().build(); }

    @PostMapping("/transactions/{id}/retry")
    public TransactionDetailResponse retryTransaction(@PathVariable Long id) {
        return transactionService.retry(id);
    }
}
