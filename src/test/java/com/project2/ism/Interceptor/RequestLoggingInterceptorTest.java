package com.project2.ism.Interceptor;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;

class RequestLoggingInterceptorTest {

    @Test
    void hidesTokenAndPasswordInUrlsAndFormBodies() {
        assertEquals("https://host/users/reset-password?token=[HIDDEN]&newPassword=[HIDDEN]",
                RequestLoggingInterceptor.hideSecrets(
                        "https://host/users/reset-password?token=abc-123&newPassword=P%40ss%26word"));
        assertEquals("token=[HIDDEN]&newPassword=[HIDDEN]",
                RequestLoggingInterceptor.hideSecretsInBody("token=abc&newPassword=secret"));
    }

    @Test
    void hidesPasswordsAndTokensInJsonBodies() {
        assertEquals("{\"email\":\"a@b.test\",\"currentPassword\":\"[HIDDEN]\",\"newPassword\":\"[HIDDEN]\"}",
                RequestLoggingInterceptor.hideSecretsInBody(
                        "{\"email\":\"a@b.test\",\"currentPassword\":\"old \\\"1\\\"\",\"newPassword\":\"new1\"}"));
        assertEquals("{\"token\":\"[HIDDEN]\",\"role\":\"ADMIN\",\"passwordExpired\":true}",
                RequestLoggingInterceptor.hideSecretsInBody(
                        "{\"token\":\"eyJ.a.b\",\"role\":\"ADMIN\",\"passwordExpired\":true}"));
    }

    @Test
    void hidesVendorCredentialsAlsoInsideListsAndLinks() {
        assertEquals("{\"data\":[{\"secretKeyUat\":\"[HIDDEN]\",\"userIdProd\":\"[HIDDEN]\",\"userId\":7}]}",
                RequestLoggingInterceptor.hideSecretsInBody(
                        "{\"data\":[{\"secretKeyUat\":\"s\",\"userIdProd\":\"u\",\"userId\":7}]}"));
        assertEquals("{\"url\":\"https://host/start?token=[HIDDEN]\",\"name\":\"x\"}",
                RequestLoggingInterceptor.hideSecretsInBody(
                        "{\"url\":\"https://host/start?token=abc\",\"name\":\"x\"}"));
    }

    @Test
    void keepsNothingOfAnUnreadableBodyThatNamesASecret() {
        String stored = RequestLoggingInterceptor.hideSecretsInBody("{\"password\":\"abc");
        assertFalse(stored.contains("abc"));
    }

    @Test
    void leavesEverythingElseAlone() {
        String url = "https://host/users/forgot-password?email=a%40b.test&tokenType=x";
        assertEquals(url, RequestLoggingInterceptor.hideSecrets(url));
        String json = "{ \"amount\": 10.50, \"userId\": 7 }";
        assertEquals(json, RequestLoggingInterceptor.hideSecretsInBody(json));
        assertNull(RequestLoggingInterceptor.hideSecretsInBody(null));
    }
}
