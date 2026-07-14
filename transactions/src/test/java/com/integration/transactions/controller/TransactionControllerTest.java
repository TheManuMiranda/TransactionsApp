package com.integration.transactions.controller;

import com.integration.transactions.dto.TransactionResponse;
import com.integration.transactions.dto.PageResponse;
import com.integration.transactions.dto.TransactionDetailResponse;
import com.integration.transactions.dto.TransactionEventResponse;
import com.integration.transactions.model.TransactionEventType;
import com.integration.transactions.model.TransactionType;
import com.integration.transactions.model.TransactionStatus;
import com.integration.transactions.exception.InvalidTransactionStateException;
import com.integration.transactions.exception.ResourceNotFoundException;
import com.integration.transactions.service.TransactionService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDateTime;
import java.util.List;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(TransactionController.class)
class TransactionControllerTest {
    @Autowired private MockMvc mockMvc;
    @MockBean private TransactionService transactionService;

    @Test
    void rejectsInvalidCreateRequest() throws Exception {
        mockMvc.perform(post("/api/v1/transaction").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.fieldErrors.externalTransactionId").exists());
    }

    @Test
    void forwardsFiltersToService() throws Exception {
        when(transactionService.findAll(eq(TransactionStatus.RECEIVED), eq(TransactionType.PAYMENT), eq("ERP"), any(), any(), eq(2), eq(10), eq("sourceSystem"), eq("ASC")))
                .thenReturn(new PageResponse<>(List.of(new TransactionResponse(1L, "EXT-1", TransactionType.PAYMENT, "ERP",
                        TransactionStatus.RECEIVED, LocalDateTime.of(2026, 7, 10, 12, 0), "{}")), 2, 10, 21, 3, false, false));

        mockMvc.perform(get("/api/v1/transactions").param("status", "RECEIVED").param("transactionType", "PAYMENT")
                        .param("sourceSystem", "ERP").param("from", "2026-07-01T00:00:00").param("to", "2026-07-31T23:59:59")
                        .param("page", "2").param("size", "10").param("sort", "sourceSystem").param("direction", "ASC"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.content[0].externalTransactionId").value("EXT-1"))
                .andExpect(jsonPath("$.page").value(2)).andExpect(jsonPath("$.size").value(10));
    }

    @Test
    void appliesDefaultPaginationValues() throws Exception {
        when(transactionService.findAll(isNull(), isNull(), isNull(), isNull(), isNull(), eq(0), eq(20), eq("receivedAt"), eq("DESC")))
                .thenReturn(pageResponse());

        mockMvc.perform(get("/api/v1/transactions"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.first").value(true)).andExpect(jsonPath("$.last").value(true));
    }

    @Test
    void returnsBadRequestForInvalidPaginationOrDirection() throws Exception {
        when(transactionService.findAll(any(), any(), any(), any(), any(), eq(0), eq(20), any(), eq("INVALID")))
                .thenThrow(new IllegalArgumentException("Invalid direction"));
        when(transactionService.findAll(any(), any(), any(), any(), any(), eq(-1), eq(20), any(), any()))
                .thenThrow(new IllegalArgumentException("Invalid page"));
        when(transactionService.findAll(any(), any(), any(), any(), any(), eq(0), eq(101), any(), any()))
                .thenThrow(new IllegalArgumentException("Invalid size"));

        mockMvc.perform(get("/api/v1/transactions").param("direction", "INVALID")).andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/v1/transactions").param("page", "-1")).andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/v1/transactions").param("size", "101")).andExpect(status().isBadRequest());
    }

    @Test
    void returnsTransactionDetailWithHistory() throws Exception {
        LocalDateTime occurredAt = LocalDateTime.of(2026, 7, 10, 12, 1);
        TransactionEventResponse event = new TransactionEventResponse(10L, TransactionStatus.RECEIVED,
                TransactionEventType.RECEIVED, "Transaction received", occurredAt, 0);
        when(transactionService.findById(1L)).thenReturn(new TransactionDetailResponse(1L, "EXT-1", TransactionType.PAYMENT,
                "ERP", TransactionStatus.RECEIVED, null, 0, null, LocalDateTime.of(2026, 7, 10, 12, 0), "{}", List.of(event)));

        mockMvc.perform(get("/api/v1/transaction/1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("RECEIVED"))
                .andExpect(jsonPath("$.events[0].eventType").value("RECEIVED"))
                .andExpect(jsonPath("$.events[0].retryAttempt").value(0));
    }

    @Test
    void processesTransactionSuccessfully() throws Exception {
        when(transactionService.process(1L)).thenReturn(processDetail(TransactionStatus.PROCESSED, null));

        mockMvc.perform(post("/api/v1/transactions/1/process"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("PROCESSED"));
    }

    @Test
    void returnsFailedTransactionForSimulatedFailure() throws Exception {
        when(transactionService.process(1L)).thenReturn(processDetail(TransactionStatus.FAILED, "Transaction processing failed"));

        mockMvc.perform(post("/api/v1/transactions/1/process"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("FAILED"))
                .andExpect(jsonPath("$.errorMessage").value("Transaction processing failed"));
    }

    @Test
    void returnsConflictForInvalidProcessingState() throws Exception {
        when(transactionService.process(1L)).thenThrow(new InvalidTransactionStateException("Transaction 1 cannot be processed from status PROCESSED"));

        mockMvc.perform(post("/api/v1/transactions/1/process"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.error").value(org.hamcrest.Matchers.containsString("cannot be processed")));
    }

    @Test
    void returnsNotFoundWhenProcessingMissingTransaction() throws Exception {
        when(transactionService.process(99L)).thenThrow(new ResourceNotFoundException("Transaction 99 was not found"));

        mockMvc.perform(post("/api/v1/transactions/99/process"))
                .andExpect(status().isNotFound());
    }

    private PageResponse<TransactionResponse> pageResponse() {
        return new PageResponse<>(List.of(new TransactionResponse(1L, "EXT-1", TransactionType.PAYMENT, "ERP",
                TransactionStatus.RECEIVED, LocalDateTime.of(2026, 7, 10, 12, 0), "{}")), 0, 20, 1, 1, true, true);
    }

    private TransactionDetailResponse processDetail(TransactionStatus status, String errorMessage) {
        return new TransactionDetailResponse(1L, "EXT-1", TransactionType.PAYMENT, "ERP", status, errorMessage, 0,
                LocalDateTime.of(2026, 7, 12, 12, 0), LocalDateTime.of(2026, 7, 10, 12, 0), "{}", List.of());
    }
}
