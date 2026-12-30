package com.project2.ism.Service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.project2.ism.Model.Payment.PaymentVendorResponseLog;
import com.project2.ism.Repository.PaymentVendorResponseLogRepository;
import com.project2.ism.util.VendorResponseLogWriter;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.ExchangeFunction;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;

import java.net.ConnectException;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** A ViMoPay call that fails leaves a row in the log, in its own transaction. */
class PayoutLogTest {

    private final VendorResponseLogWriter writer = mock(VendorResponseLogWriter.class);

    @Test
    void anHttpError_isLoggedWithItsStatusAndBody() {
        ExchangeFunction serverError = request -> Mono.just(
                ClientResponse.create(HttpStatus.BAD_GATEWAY).body("<html>gateway down</html>").build());

        PaymentVendorResponseLog row = failedPayout(serverError);

        assertEquals(502, row.getStatusCode());
        assertEquals("<html>gateway down</html>", row.getEncryptedResponse());
        assertEquals("{\"merchantRefId\":\"MER7\"}", row.getRequestPayload());
        assertTrue(row.getDecryptedResponse().startsWith("ERROR: "));
    }

    @Test
    void noConnection_isLoggedWithStatusZero() {
        ExchangeFunction refused = request -> Mono.error(new ConnectException("Connection refused"));

        PaymentVendorResponseLog row = failedPayout(refused);

        assertEquals(0, row.getStatusCode());
        assertTrue(row.getDecryptedResponse().contains("Connection refused"));
    }

    private PaymentVendorResponseLog failedPayout(ExchangeFunction exchange) {
        VimoPayClientService client = new VimoPayClientService(mock(PaymentVendorCredentialsService.class),
                mock(PaymentVendorCryptoService.class), mock(VendorBankService.class), mock(VendorStateService.class),
                mock(VendorPurposeService.class), mock(VendorBillerCategoryService.class),
                mock(VendorBillerCodeService.class), mock(PaymentVendorResponseLogRepository.class), writer,
                new ObjectMapper(), WebClient.builder().exchangeFunction(exchange));

        assertThrows(RuntimeException.class, () -> client.callPostEncrypted(1L, "https://vendor.test",
                "/payoutapi/api/Payment/payout", "token", "sealed", "{\"merchantRefId\":\"MER7\"}"));

        ArgumentCaptor<PaymentVendorResponseLog> saved = ArgumentCaptor.forClass(PaymentVendorResponseLog.class);
        verify(writer).write(saved.capture());
        return saved.getValue();
    }
}
