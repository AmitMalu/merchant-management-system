package com.project2.ism.Service.Nixasoft;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.project2.ism.Model.Payment.PaymentVendorCredentials;
import com.project2.ism.Model.Payment.PaymentVendorResponseLog;
import com.project2.ism.Repository.PaymentVendorResponseLogRepository;
import com.project2.ism.Service.PaymentVendorCredentialsService;
import com.project2.ism.util.NixasoftCrypto;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.reactive.function.client.WebClient;

import javax.net.ssl.SSLHandshakeException;
import java.net.ConnectException;
import java.net.UnknownHostException;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The calls to Nixasoft (NIXAFIN): beneficiary register and enquiry, payout, status check and wallet balance.
 *
 * It only talks to Nixasoft. It does not decide what a payout's state is and never tries a call again.
 *
 * Credentials come from the vendor's row on the Payment Vendor Credentials screen, for its active environment:
 * Base URL = base URL, Secret Key = the apiToken, Encrypt/Decrypt Key = the AES key. Salt key and user id are not
 * used. The apiToken is sent as a header and is never written to a log.
 */
@Service
public class NixasoftClient {

    private static final Logger log = LoggerFactory.getLogger(NixasoftClient.class);

    static final String REGISTER_PATH = "/api/v3/service/payout/beneficiary/register";
    static final String ENQUIRY_PATH = "/api/v3/service/payout/beneficiary/enquiry";
    static final String PAYOUT_PATH = "/api/v3/service/payout/payout/initiate";
    static final String STATUS_PATH = "/api/service/check-status";
    static final String BALANCE_PATH = "/api/service/get_balance";

    /** The fields of a beneficiary registration, named as Nixasoft names them. */
    public record Beneficiary(String beneCode, String beneficiaryName, String accountNumber, String ifscCode,
                              String bankName, String mobileNumber, String emailId, String requestId) {
    }

    /** The fields of one payout, named as Nixasoft names them. */
    public record Payout(String beneCode, String requestId, java.math.BigDecimal amount, String mobileNumber,
                         String beneficiaryName, String accountNumber, String ifscCode, String bankName,
                         String transferMode, String emailId, String purpose) {
    }

    private record Credentials(String baseUrl, String apiToken, String key) {
    }

    private final PaymentVendorCredentialsService credentialsService;
    private final PaymentVendorResponseLogRepository logRepository;
    private final ObjectMapper objectMapper;
    private final WebClient webClient;

    /** How long to wait for an answer before calling it unknown. */
    @Value("${nixasoft.timeout-seconds:45}")
    private int timeoutSeconds = 45;

    public NixasoftClient(PaymentVendorCredentialsService credentialsService,
                          PaymentVendorResponseLogRepository logRepository,
                          ObjectMapper objectMapper,
                          WebClient.Builder webClientBuilder) {
        this.credentialsService = credentialsService;
        this.logRepository = logRepository;
        this.objectMapper = objectMapper;
        this.webClient = webClientBuilder.build();
    }

    public NixasoftReply registerBeneficiary(Long vendorId, Beneficiary beneficiary) {
        return encrypted(vendorId, "nixasoft-beneficiary-register", REGISTER_PATH, beneficiary);
    }

    public NixasoftReply enquireBeneficiary(Long vendorId, String beneCode, String emailId) {
        Map<String, String> body = new LinkedHashMap<>();
        body.put("beneCode", beneCode);
        body.put("emailId", emailId);
        return encrypted(vendorId, "nixasoft-beneficiary-enquiry", ENQUIRY_PATH, body);
    }

    public NixasoftReply initiatePayout(Long vendorId, Payout payout) {
        return encrypted(vendorId, "nixasoft-payout", PAYOUT_PATH, payout);
    }

    public NixasoftReply checkStatus(Long vendorId, String requestId) {
        return plain(vendorId, "nixasoft-check-status", STATUS_PATH, Map.of("requestId", requestId));
    }

    public NixasoftReply getBalance(Long vendorId) {
        return plain(vendorId, "nixasoft-balance", BALANCE_PATH, null);
    }

    // ---------------------------------------------------------------------------------------------------------

    private NixasoftReply encrypted(Long vendorId, String api, String path, Object payload) {
        Credentials credentials;
        String plainJson;
        String sent;
        try {
            credentials = credentials(vendorId);
            plainJson = objectMapper.writeValueAsString(payload);
            sent = objectMapper.writeValueAsString(
                    Map.of("encryptedData", NixasoftCrypto.encrypt(plainJson, credentials.key())));
        } catch (RuntimeException | JsonProcessingException e) {
            return notSent(vendorId, api, e);
        }
        return call(vendorId, api, path, credentials, plainJson, sent);
    }

    private NixasoftReply plain(Long vendorId, String api, String path, Object payload) {
        Credentials credentials;
        String json;
        try {
            credentials = credentials(vendorId);
            json = payload == null ? null : objectMapper.writeValueAsString(payload);
        } catch (RuntimeException | JsonProcessingException e) {
            return notSent(vendorId, api, e);
        }
        return call(vendorId, api, path, credentials, json, json);
    }

    /** Notes that Nixasoft called us about one of our payouts. What they sent is not believed, so it is not kept. */
    public void recordCallback(Long vendorId, String requestId) {
        save(vendorId, "nixasoft-callback", "{\"requestId\":\"" + requestId + "\"}", null, null, 200, null);
    }

    private NixasoftReply notSent(Long vendorId, String api, Exception e) {
        log.error("{} not sent: {}", api, e.getMessage());
        save(vendorId, api, null, null, "Not sent: " + e.getMessage(), 0, null);
        return NixasoftReply.notSent(e.getMessage());
    }

    private record Raw(int status, String body) {
    }

    private NixasoftReply call(Long vendorId, String api, String path, Credentials credentials,
                               String plainRequest, String sentBody) {
        Raw raw;
        try {
            WebClient.RequestBodySpec request = webClient.post()
                    .uri(credentials.baseUrl() + path)
                    .contentType(MediaType.APPLICATION_JSON)
                    .header("apiToken", credentials.apiToken());
            WebClient.RequestHeadersSpec<?> ready = sentBody == null ? request : request.bodyValue(sentBody);
            raw = ready
                    .exchangeToMono(response -> response.bodyToMono(String.class)
                            .defaultIfEmpty("")
                            .map(body -> new Raw(response.statusCode().value(), body)))
                    .timeout(Duration.ofSeconds(timeoutSeconds))
                    .block();
        } catch (Exception e) {
            boolean neverReached = neverReached(e);
            log.error("{} failed | sent={} | {}", api, neverReached ? "no" : "maybe", e.getMessage());
            save(vendorId, api, plainRequest, sentBody, e.getMessage(), 0, null);
            return neverReached ? NixasoftReply.notSent(e.getMessage()) : NixasoftReply.noAnswer(0, e.getMessage());
        }
        if (raw == null) {
            return NixasoftReply.noAnswer(0, "No answer from Nixasoft");
        }

        JsonNode body = read(raw.body(), credentials.key());
        save(vendorId, api, plainRequest, sentBody, raw.body(), raw.status(), body == null ? null : body.toString());
        if (body == null) {
            log.warn("{} answer could not be read | http={}", api, raw.status());
            return NixasoftReply.noAnswer(raw.status(), "Unreadable answer (HTTP " + raw.status() + ")");
        }
        NixasoftReply reply = NixasoftReply.answered(raw.status(), body);
        log.info("{} answered | http={} | statuscode={} | status={} | message={}",
                api, raw.status(), reply.statusCode(), reply.field("status"), reply.message());
        return reply;
    }

    /**
     * The answer as JSON. Nixasoft says the beneficiary and payout answers come encrypted but does not say under
     * which name, so every text field is tried: GCM only opens what was really encrypted with our key.
     * Null when it is not a JSON object.
     */
    private JsonNode read(String raw, String key) {
        JsonNode root = parse(raw);
        if (root == null) {
            return null;
        }
        Iterator<JsonNode> values = root.elements();
        while (values.hasNext()) {
            JsonNode value = values.next();
            // 40 is shorter than any encrypted JSON object, and longer than the plain status words and codes
            if (value.isTextual() && value.asText().length() >= 40) {
                try {
                    JsonNode opened = parse(NixasoftCrypto.decrypt(value.asText(), key));
                    if (opened != null) {
                        return opened;
                    }
                } catch (IllegalArgumentException ignored) {
                    // a long plain message, not encrypted data
                }
            }
        }
        return root;
    }

    private JsonNode parse(String json) {
        try {
            JsonNode node = objectMapper.readTree(json);
            return node != null && node.isObject() ? node : null;
        } catch (JsonProcessingException e) {
            return null;
        }
    }

    /** True only when the request cannot have arrived: the connection was never made. */
    private static boolean neverReached(Throwable e) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (t instanceof ConnectException || t instanceof UnknownHostException
                    || t instanceof SSLHandshakeException) {
                return true;
            }
            if (t.getCause() == t) {
                break;
            }
        }
        return false;
    }

    private Credentials credentials(Long vendorId) {
        PaymentVendorCredentials row = credentialsService.getCredentials(vendorId);
        boolean uat = "UAT".equalsIgnoreCase(row.getActiveEnvironment());
        if (!uat && !"PROD".equalsIgnoreCase(row.getActiveEnvironment())) {
            throw new IllegalStateException("Active environment must be UAT or PROD for vendor " + vendorId);
        }
        String baseUrl = uat ? row.getBaseUrlUat() : row.getBaseUrlProd();
        String apiToken = uat ? row.getSecretKeyUat() : row.getSecretKeyProd();
        String key = uat ? row.getEncryptDecryptKeyUat() : row.getEncryptDecryptKeyProd();
        if (isBlank(baseUrl) || isBlank(apiToken) || isBlank(key)) {
            throw new IllegalStateException(
                    "Base URL, Secret Key (apiToken) and Encrypt/Decrypt Key are needed for vendor " + vendorId);
        }
        return new Credentials(baseUrl.trim().replaceAll("/+$", ""), apiToken.trim(), key.trim());
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }

    private void save(Long vendorId, String api, String plainRequest, String sentBody, String answer,
                      int status, String decrypted) {
        try {
            PaymentVendorResponseLog entry = new PaymentVendorResponseLog();
            entry.setVendorId(vendorId);
            entry.setApiName(api);
            entry.setRequestPayload(orNa(plainRequest));
            entry.setEncryptedRequest(orNa(sentBody));
            entry.setEncryptedResponse(orNa(answer));
            entry.setDecryptedResponse(orNa(decrypted));
            entry.setStatusCode(status);
            entry.setCreatedOn(LocalDateTime.now());
            logRepository.save(entry);
        } catch (Exception e) {
            log.warn("Could not save the {} log: {}", api, e.getMessage());
        }
    }

    private static String orNa(String s) {
        return s == null ? "N/A" : s;
    }
}
