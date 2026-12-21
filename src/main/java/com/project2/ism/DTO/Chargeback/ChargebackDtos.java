package com.project2.ism.DTO.Chargeback;

import com.project2.ism.Model.Chargeback.ChargebackPriority;
import com.project2.ism.Model.Chargeback.ChargebackReason;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/** Requests and responses of the Chargeback APIs. */
public final class ChargebackDtos {

    private ChargebackDtos() {
    }

    // ------------------------------------------------------------------ requests

    /** Admin opens a case from a bank notice. The merchant and the amount are checked against the transaction. */
    public record OpenCaseRequest(Long merchantId, String transactionRef, BigDecimal disputedAmount,
                                  ChargebackReason reason, ChargebackPriority priority, String bankName,
                                  String bankReference, LocalDate bankNoticeDate, LocalDate followUpDate,
                                  String note) {
    }

    /** A message on the case (admin note, request for details, merchant reply, bank reply). */
    public record MessageRequest(String message, Boolean visibleToMerchant) {
    }

    public record SendToBankRequest(List<String> to, List<String> cc, String subject, String message,
                                    List<Long> attachmentIds) {
    }

    public record UpdateCaseRequest(ChargebackPriority priority, LocalDate followUpDate, String bankName,
                                    String bankReference) {
    }

    public record AssignRequest(Long userId) {
    }

    public record ResolveRequest(String outcome, String message) {
    }

    public record CancelRequest(String reason) {
    }

    // ------------------------------------------------------------------ responses

    public record TransactionRow(Long internalId, String transactionRef, String rrn, String authCode,
                                 LocalDateTime date, BigDecimal amount, String cardLast4, String cardBrand,
                                 String status, boolean settled, Long merchantId, String merchantName,
                                 String openCaseNumber) {
    }

    /** One row of the case list. */
    public record CaseRow(Long id, String caseNumber, Long merchantId, String merchantName, String transactionRef,
                          BigDecimal disputedAmount, String reason, String reasonLabel, String priority,
                          String status, String statusLabel, String resolution, LocalDate bankNoticeDate,
                          LocalDate followUpDate, boolean dueSoon, boolean needsAdminAttention,
                          BigDecimal lienAmount, String assignedToName, LocalDateTime createdAt,
                          LocalDateTime updatedAt) {
    }

    public record EventView(Long id, String type, String actorType, String actorName, String message,
                            boolean visibleToMerchant, String fromStatus, String toStatus, LocalDateTime createdAt,
                            List<AttachmentView> attachments) {
    }

    public record AttachmentView(Long id, Long eventId, String category, String fileName, String contentType,
                                 long sizeBytes, String uploadedByType, String uploadedByName,
                                 boolean visibleToMerchant, LocalDateTime createdAt) {
    }

    public record WalletView(BigDecimal availableBalance, BigDecimal lienAmount, BigDecimal disputeHold,
                             BigDecimal withdrawable) {
    }

    /** The full case for the admin: every event and file, internal ones included. */
    public record CaseDetail(CaseRow summary, String rrn, String authCode, String cardLast4, String cardBrand,
                             LocalDateTime transactionDate, BigDecimal transactionAmount, String bankName,
                             String bankReference, String openedByName, BigDecimal debitedAmount, Long debitLedgerId,
                             LocalDateTime resolvedAt, LocalDateTime closedAt, WalletView wallet,
                             List<String> allowedActions, List<EventView> events, List<AttachmentView> attachments) {
    }

    /** The case as the merchant sees it: only the visible events and files, and no wallet internals. */
    public record MerchantCaseDetail(CaseRow summary, String rrn, String cardLast4, String cardBrand,
                                     LocalDateTime transactionDate, BigDecimal transactionAmount,
                                     boolean canReply, List<EventView> events, List<AttachmentView> attachments) {
    }

    public record DashboardSummary(long openCases, long underReview, long evidenceQueue, long dueSoon, long won,
                                   long lost, BigDecimal disputedVolume, Double winRatePercent) {
    }

    public record MerchantSummary(long openCases, long needsYourReply, long unseenUpdates, BigDecimal amountHeld) {
    }

    public record PageResult<T>(List<T> items, long total, int page, int size) {
    }

    public record ApiError(int status, String message, List<String> fieldMessages) {
    }
}
