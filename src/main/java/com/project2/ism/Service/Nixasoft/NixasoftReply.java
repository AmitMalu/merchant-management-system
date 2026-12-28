package com.project2.ism.Service.Nixasoft;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.MissingNode;

import java.math.BigDecimal;

/**
 * What came back from one call to Nixasoft, already decrypted.
 *
 * The kind matters for money:
 * NOT_SENT  - the request certainly never reached Nixasoft (no credentials, could not connect);
 * NO_ANSWER - it may have reached them, but there is no readable answer (timeout, broken connection, odd page),
 *             so nobody knows what happened;
 * ANSWERED  - Nixasoft answered. It may still be a refusal: read statusCode and httpStatus.
 */
public record NixasoftReply(Kind kind, int httpStatus, JsonNode body, String error) {

    public enum Kind { NOT_SENT, NO_ANSWER, ANSWERED }

    static NixasoftReply notSent(String error) {
        return new NixasoftReply(Kind.NOT_SENT, 0, MissingNode.getInstance(), error);
    }

    static NixasoftReply noAnswer(int httpStatus, String error) {
        return new NixasoftReply(Kind.NO_ANSWER, httpStatus, MissingNode.getInstance(), error);
    }

    static NixasoftReply answered(int httpStatus, JsonNode body) {
        return new NixasoftReply(Kind.ANSWERED, httpStatus, body, null);
    }

    public boolean answered() {
        return kind == Kind.ANSWERED;
    }

    /** "TXN", "TXP", "ERR" or null. */
    public String statusCode() {
        return text(body, "statuscode");
    }

    /** Nixasoft's own message, or why there is no answer. */
    public String message() {
        String message = text(body, "message");
        return message != null ? message : error;
    }

    /** A field at the top of the answer (check-status and balance answers are flat). */
    public String field(String name) {
        return text(body, name);
    }

    /** A field inside "data" (beneficiary and payout answers). */
    public String dataField(String name) {
        return text(body.path("data"), name);
    }

    /** An amount sent as text, for example "Main Balance". Null when it is missing or not a number. */
    public BigDecimal amount(String name) {
        String value = field(name);
        if (value == null) {
            return null;
        }
        try {
            return new BigDecimal(value.replace(",", "").trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static String text(JsonNode node, String name) {
        JsonNode value = node.path(name);
        if (!value.isValueNode() || value.isNull()) {
            return null;
        }
        String text = value.asText();
        return text.isBlank() ? null : text;
    }
}
