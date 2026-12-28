package com.project2.ism.Service.Nixasoft;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.project2.ism.Model.Payment.PaymentVendorCredentials;
import com.project2.ism.Model.Payment.PaymentVendorResponseLog;
import com.project2.ism.Repository.PaymentVendorResponseLogRepository;
import com.project2.ism.Service.PaymentVendorCredentialsService;
import com.project2.ism.util.NixasoftCrypto;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;
import org.springframework.web.reactive.function.client.ClientRequest;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.ExchangeFunction;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientRequestException;
import reactor.core.publisher.Mono;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.math.BigDecimal;
import java.net.ConnectException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** The Nixasoft encryption and calls, against a made-up vendor: nothing leaves the machine. */
class NixasoftClientTest {

    private static final String KEY = Base64.getEncoder().encodeToString(new byte[32]);
    private static final String TOKEN = "test-token";

    private final PaymentVendorCredentialsService credentialsService = mock(PaymentVendorCredentialsService.class);
    private final PaymentVendorResponseLogRepository logs = mock(PaymentVendorResponseLogRepository.class);
    private final List<ClientRequest> requests = new ArrayList<>();

    @BeforeEach
    void credentials() {
        PaymentVendorCredentials row = new PaymentVendorCredentials();
        row.setActiveEnvironment("PROD");
        row.setBaseUrlProd("https://vendor.test/");
        row.setSecretKeyProd(TOKEN);
        row.setEncryptDecryptKeyProd(KEY);
        when(credentialsService.getCredentials(7L)).thenReturn(row);
    }

    // ---------------------------------------------------------------- encryption

    @Test
    void whatIsEncryptedComesBack() {
        String sealed = NixasoftCrypto.encrypt("{\"a\":\"₹100\"}", KEY);

        assertEquals("{\"a\":\"₹100\"}", NixasoftCrypto.decrypt(sealed, KEY));
        assertNotEquals(sealed, NixasoftCrypto.encrypt("{\"a\":\"₹100\"}", KEY), "a new IV every time");
    }

    @Test
    void theLayoutIsIvThenTagThenCiphertext() throws Exception {
        String plain = "a payload longer than one AES block, to be clear about the order";
        byte[] out = Base64.getDecoder().decode(NixasoftCrypto.encrypt(plain, KEY));
        assertEquals(12 + 16 + plain.length(), out.length);

        // Put it back in Java's own order (ciphertext, then tag) and open it with plain JCE
        byte[] sealed = new byte[out.length - 12];
        System.arraycopy(out, 28, sealed, 0, out.length - 28);
        System.arraycopy(out, 12, sealed, out.length - 28, 16);
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(new byte[32], "AES"),
                new GCMParameterSpec(128, Arrays.copyOf(out, 12)));

        assertEquals(plain, new String(cipher.doFinal(sealed), StandardCharsets.UTF_8));
    }

    @Test
    void changedDataOrAWrongKeyIsRefused() {
        byte[] out = Base64.getDecoder().decode(NixasoftCrypto.encrypt("{}", KEY));
        out[out.length - 1] ^= 1;
        String changed = Base64.getEncoder().encodeToString(out);
        byte[] other = new byte[32];
        other[0] = 1;

        assertThrows(IllegalArgumentException.class, () -> NixasoftCrypto.decrypt(changed, KEY));
        assertThrows(IllegalArgumentException.class, () -> NixasoftCrypto.decrypt(
                NixasoftCrypto.encrypt("{}", KEY), Base64.getEncoder().encodeToString(other)));
        assertThrows(IllegalArgumentException.class, () -> NixasoftCrypto.encrypt("{}", "c2hvcnQ="));
    }

    // ---------------------------------------------------------------- calls

    @Test
    void aPayoutGoesEncryptedAndTheEncryptedAnswerIsOpened() {
        String answer = NixasoftCrypto.encrypt(
                "{\"statuscode\":\"TXP\",\"message\":\"queued\",\"data\":{\"apiTxnId\":\"N1\",\"status\":\"PENDING\"}}",
                KEY);
        NixasoftClient client = client(200, "{\"data\":\"" + answer + "\"}");

        NixasoftReply reply = client.initiatePayout(7L, payout());

        assertEquals(NixasoftReply.Kind.ANSWERED, reply.kind());
        assertEquals("TXP", reply.statusCode());
        assertEquals("N1", reply.dataField("apiTxnId"));
        assertEquals("PENDING", reply.dataField("status"));
        assertEquals(URI.create("https://vendor.test/api/v3/service/payout/payout/initiate"), requests.get(0).url());
        assertEquals(TOKEN, requests.get(0).headers().getFirst("apiToken"));
    }

    @Test
    void theAccountNumberIsSentOnlyEncryptedAndTheTokenIsNeverSaved() {
        client(200, "{\"statuscode\":\"TXN\"}").initiatePayout(7L, payout());

        ArgumentCaptor<PaymentVendorResponseLog> saved = ArgumentCaptor.forClass(PaymentVendorResponseLog.class);
        verify(logs).save(saved.capture());
        PaymentVendorResponseLog entry = saved.getValue();
        assertFalse(entry.getEncryptedRequest().contains("1234567890"));
        assertTrue(entry.getEncryptedRequest().contains("encryptedData"));
        for (String text : List.of(entry.getRequestPayload(), entry.getEncryptedRequest(),
                entry.getEncryptedResponse(), entry.getDecryptedResponse())) {
            assertFalse(text.contains(TOKEN));
        }
    }

    @Test
    void aPlainRefusalIsReadWithItsHttpStatus() {
        NixasoftReply reply = client(422, "{\"statuscode\":\"ERR\",\"message\":\"Duplicate requestId\"}")
                .initiatePayout(7L, payout());

        assertTrue(reply.answered());
        assertEquals(422, reply.httpStatus());
        assertEquals("ERR", reply.statusCode());
        assertEquals("Duplicate requestId", reply.message());
    }

    @Test
    void theBalanceKeysHaveSpaces() {
        NixasoftReply reply = client(200,
                "{\"statuscode\":\"TXN\",\"Main Balance\":\"15000.50\",\"Lock Balance\":\"0\"}").getBalance(7L);

        assertEquals(new BigDecimal("15000.50"), reply.amount("Main Balance"));
        assertNull(reply.amount("Upi Balance"));
    }

    @Test
    void aPageThatIsNotJsonMeansNobodyKnows() {
        NixasoftReply reply = client(502, "<html>Bad gateway</html>").initiatePayout(7L, payout());

        assertEquals(NixasoftReply.Kind.NO_ANSWER, reply.kind());
    }

    @Test
    void noConnectionMeansItWasNotSent() {
        NixasoftClient client = client(request -> Mono.error(new WebClientRequestException(
                new ConnectException("refused"), request.method(), request.url(), request.headers())));

        assertEquals(NixasoftReply.Kind.NOT_SENT, client.initiatePayout(7L, payout()).kind());
    }

    @Test
    void aBrokenConnectionMeansNobodyKnows() {
        NixasoftClient client = client(request -> Mono.error(new WebClientRequestException(
                new java.io.IOException("Connection reset by peer"), request.method(), request.url(),
                request.headers())));

        assertEquals(NixasoftReply.Kind.NO_ANSWER, client.initiatePayout(7L, payout()).kind());
    }

    @Test
    void withoutCredentialsNothingIsSent() {
        when(credentialsService.getCredentials(8L)).thenThrow(new RuntimeException("no credentials"));

        NixasoftReply reply = client(200, "{}").checkStatus(8L, "MER1");

        assertEquals(NixasoftReply.Kind.NOT_SENT, reply.kind());
        assertTrue(requests.isEmpty());
    }

    // ----------------------------------------------------------------

    private static NixasoftClient.Payout payout() {
        return new NixasoftClient.Payout("BEN1", "MER1", new BigDecimal("100"), "9999999999", "Test Person",
                "1234567890", "HDFC0000001", "HDFC Bank", "IMPS", "a@b.test", "payout");
    }

    private NixasoftClient client(int status, String body) {
        return client(request -> Mono.just(ClientResponse.create(HttpStatus.valueOf(status))
                .header("Content-Type", "application/json")
                .body(body)
                .build()));
    }

    private NixasoftClient client(ExchangeFunction vendor) {
        WebClient.Builder builder = WebClient.builder().exchangeFunction(request -> {
            requests.add(request);
            return vendor.exchange(request);
        });
        return new NixasoftClient(credentialsService, logs, new ObjectMapper(), builder);
    }
}
