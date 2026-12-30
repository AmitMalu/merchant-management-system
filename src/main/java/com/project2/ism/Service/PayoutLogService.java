package com.project2.ism.Service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.project2.ism.DTO.PayoutDTO.PayoutLogDto;
import com.project2.ism.Model.Payment.PaymentVendorResponseLog;
import com.project2.ism.Repository.PaymentVendorResponseLogRepository;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.Path;
import jakarta.persistence.criteria.Predicate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The payout calls of both vendors, read from the vendor response log. The same table holds card and bill payment
 * calls, so the payout ones are picked out by the name of the call. Reads only.
 */
@Service
public class PayoutLogService {

    private static final String NIXASOFT = "nixasoft-";
    private static final String MASTER = "/masterapi/";

    private final PaymentVendorResponseLogRepository logs;
    private final ObjectMapper objectMapper;
    private final String vimoPayoutPath;

    public PayoutLogService(PaymentVendorResponseLogRepository logs, ObjectMapper objectMapper,
                            @Value("${vimo.api.path.payout}") String vimoPayoutPath) {
        this.logs = logs;
        this.objectMapper = objectMapper;
        this.vimoPayoutPath = vimoPayoutPath;
    }

    /**
     * vendor: VIMOPAY or NIXASOFT. type: TRANSFER, STATUS, BALANCE, BENEFICIARY, CALLBACK, TOKEN or MASTER.
     * errorsOnly: calls that did not get an HTTP 200. Anything left empty is not filtered on. Newest first.
     */
    public Page<PayoutLogDto> search(String vendor, String type, boolean errorsOnly, String reference,
                                     LocalDate start, LocalDate end, int page, int size) {
        String wantedVendor = code(vendor);
        String wantedType = code(type);
        String wantedReference = reference == null ? "" : reference.trim();

        Specification<PaymentVendorResponseLog> spec = (root, query, cb) -> {
            Path<String> api = root.get("apiName");
            List<Predicate> where = new ArrayList<>();

            Predicate nixasoft = cb.like(api, NIXASOFT + "%");
            Predicate vimoPay = cb.or(cb.equal(api, vimoPayoutPath), cb.equal(api, "TOKEN"),
                    cb.like(api, MASTER + "%"), cb.like(api, "CALLBACK%"));
            where.add("NIXASOFT".equals(wantedVendor) ? nixasoft
                    : "VIMOPAY".equals(wantedVendor) ? vimoPay : cb.or(nixasoft, vimoPay));
            if (!wantedType.isEmpty()) {
                where.add(ofType(wantedType, api, cb));
            }
            if (errorsOnly) {
                where.add(cb.or(cb.isNull(root.get("statusCode")), cb.notEqual(root.get("statusCode"), 200)));
            }
            if (!wantedReference.isEmpty()) {
                // "!" as the escape character: a backslash is read differently by MySQL
                String pattern = "%" + wantedReference.replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%";
                where.add(cb.or(cb.like(root.get("requestPayload"), pattern, '!'),
                        cb.like(root.get("decryptedResponse"), pattern, '!'),
                        cb.like(root.get("encryptedResponse"), pattern, '!')));
            }
            if (start != null) {
                where.add(cb.greaterThanOrEqualTo(root.get("createdOn"), start.atStartOfDay()));
            }
            if (end != null) {
                where.add(cb.lessThan(root.get("createdOn"), end.plusDays(1).atStartOfDay()));
            }
            return cb.and(where.toArray(new Predicate[0]));
        };

        PageRequest newestFirst = PageRequest.of(Math.max(page, 0), Math.min(Math.max(size, 1), 200),
                Sort.by(Sort.Direction.DESC, "createdOn", "id"));
        return logs.findAll(spec, newestFirst).map(this::view);
    }

    private Predicate ofType(String type, Path<String> api, CriteriaBuilder cb) {
        return switch (type) {
            case "TRANSFER" -> cb.or(cb.equal(api, vimoPayoutPath), cb.equal(api, "nixasoft-payout"));
            case "STATUS" -> cb.equal(api, "nixasoft-check-status");
            case "BALANCE" -> cb.equal(api, "nixasoft-balance");
            case "BENEFICIARY" -> cb.like(api, "nixasoft-beneficiary%");
            case "CALLBACK" -> cb.or(cb.like(api, "CALLBACK%"), cb.equal(api, "nixasoft-callback"));
            case "TOKEN" -> cb.equal(api, "TOKEN");
            case "MASTER" -> cb.like(api, MASTER + "%");
            default -> cb.disjunction();
        };
    }

    private PayoutLogDto view(PaymentVendorResponseLog row) {
        String api = row.getApiName() == null ? "" : row.getApiName();
        String request = text(row.getRequestPayload());
        String decrypted = text(row.getDecryptedResponse());
        String received = text(row.getEncryptedResponse());
        // the readable answer: what was opened, or the answer itself when it was never encrypted
        String response = decrypted != null ? decrypted : received;

        JsonNode asked = json(request);
        JsonNode answered = json(response);
        String reference = first(asked, "merchantRefId", "requestId", "beneCode");
        if (reference == null) {
            reference = first(answered, "merchantRefId", "requestId");
        }
        return new PayoutLogDto(row.getId(), row.getCreatedOn(), api.startsWith(NIXASOFT) ? "Nixasoft" : "ViMoPay",
                action(api), reference, row.getStatusCode(), result(answered, json(received), response), request,
                response, text(row.getEncryptedRequest()), received);
    }

    private String action(String api) {
        if (api.equals(vimoPayoutPath) || api.equals("nixasoft-payout")) return "Transfer";
        if (api.equals("nixasoft-check-status")) return "Status check";
        if (api.equals("nixasoft-balance")) return "Balance check";
        if (api.equals("nixasoft-beneficiary-register")) return "Add beneficiary";
        if (api.equals("nixasoft-beneficiary-enquiry")) return "Check beneficiary";
        if (api.equals("nixasoft-callback")) return "Callback";
        if (api.startsWith("CALLBACK")) return api.contains("ERROR") ? "Callback (error)" : "Callback";
        if (api.equals("TOKEN")) return "Login token";
        if (api.startsWith(MASTER)) return "Bank / state list";
        return api;
    }

    /** One line saying what came back: the vendor's status, message and code. */
    private String result(JsonNode answered, JsonNode wrapper, String response) {
        String status = first(answered, "txnStatus", "status");
        String message = first(answered, "responseMessage", "message");
        String code = first(answered, "txnStatusCode", "statuscode", "responseCode");
        if (message == null) message = first(wrapper, "message");
        if (code == null) code = first(wrapper, "responseCode", "statuscode");

        List<String> parts = new ArrayList<>();
        if (status != null) parts.add(status);
        if (message != null && !message.equals(status)) parts.add(message);
        if (code != null) parts.add("code " + code);
        if (!parts.isEmpty()) {
            return cut(String.join(" | ", parts));
        }
        return response == null || answered != null ? "" : cut(response);
    }

    private JsonNode json(String value) {
        if (value == null || !value.startsWith("{")) {
            return null;
        }
        try {
            return objectMapper.readTree(value);
        } catch (JsonProcessingException e) {
            return null;
        }
    }

    /** The first of these fields that has a value, at the top or under "data". */
    private static String first(JsonNode node, String... names) {
        if (node == null) {
            return null;
        }
        for (JsonNode where : new JsonNode[]{node, node.path("data")}) {
            for (String name : names) {
                JsonNode value = where.path(name);
                if (value.isValueNode() && !value.isNull() && !value.asText().isBlank()) {
                    return value.asText();
                }
            }
        }
        return null;
    }

    /** The log writes "N/A" for nothing. */
    private static String text(String value) {
        return value == null || value.isBlank() || value.equals("N/A") ? null : value;
    }

    private static String code(String value) {
        String v = value == null ? "" : value.trim().toUpperCase(Locale.ROOT);
        return v.equals("ALL") ? "" : v;
    }

    private static String cut(String value) {
        return value.length() > 160 ? value.substring(0, 160) + "..." : value;
    }
}
