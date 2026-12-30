package com.project2.ism.DTO.PayoutDTO;

import java.time.LocalDateTime;

/**
 * One call to or from a payout vendor, as the Payout Logs screen shows it. request and response are readable;
 * sentToVendor and receivedFromVendor are the bytes on the wire (often encrypted), for the vendor's support.
 */
public record PayoutLogDto(Long id, LocalDateTime createdOn, String vendor, String action, String reference,
                           Integer httpStatus, String result, String request, String response, String sentToVendor,
                           String receivedFromVendor) {
}
