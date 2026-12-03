package com.project2.ism.Service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.project2.ism.Model.VendorTransactions;
import com.project2.ism.Repository.FranchiseOrMerchantNotificationLogRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/** The merchant / franchise notification for uploaded rows carries clean ids, even for a row saved with an apostrophe. */
class UploadNotificationCleanValuesTest {

    private MosambeeTransactionService sender;
    private FranchiseOrMerchantNotificationLogRepository logs;
    private UploadNotificationService service;
    private final ObjectMapper mapper = new ObjectMapper();

    @BeforeEach
    void setUp() {
        sender = mock(MosambeeTransactionService.class);
        logs = mock(FranchiseOrMerchantNotificationLogRepository.class);
        service = new UploadNotificationService(sender, logs, mapper);
    }

    private static VendorTransactions row(String txnId, String mid, String tid) {
        VendorTransactions t = new VendorTransactions();
        t.setTransactionReferenceId(txnId);
        t.setMid(mid);
        t.setTid(tid);
        t.setAmount(new BigDecimal("500"));
        t.setDate(LocalDateTime.of(2026, 11, 26, 10, 0));
        return t;
    }

    @Test
    void payloadCarriesCleanTransactionMidAndTid_evenWhenTheRowHasAnApostrophe() throws Exception {
        service.notifyUploadedTransactions(List.of(row("'7405252094", "'KFI738", "'43148023")));

        ArgumentCaptor<String> payload = ArgumentCaptor.forClass(String.class);
        verify(sender).processFranchiseOrMerchantNotification(any(), payload.capture());
        JsonNode json = mapper.readTree(payload.getValue());
        assertEquals("7405252094", json.path("transactionID").asText());
        assertEquals("KFI738", json.path("merchantId").asText());
        assertEquals("43148023", json.path("transactionTerminalId").asText());
    }

    @Test
    void doesNotNotifyAgain_whenTheTransactionWasAlreadySentUnderEitherSpelling() {
        // an older row was notified with the apostrophe; the same payment must not be sent a second time
        when(logs.existsSentByTxnId("'7405252094")).thenReturn(true);

        service.notifyUploadedTransactions(List.of(row("7405252094", "KFI738", "43148023")));

        verify(sender, never()).processFranchiseOrMerchantNotification(any(), anyString());
    }

    @Test
    void notifiesACleanRowNormally() {
        service.notifyUploadedTransactions(List.of(row("7405252094", "KFI738", "43148023")));

        verify(sender).processFranchiseOrMerchantNotification(any(), anyString());
    }
}
