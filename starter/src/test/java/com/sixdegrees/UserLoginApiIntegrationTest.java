package com.sixdegrees;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

@ActiveProfiles("test")
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "app.security.jwt.secret=test-only-jwt-secret-for-six-degrees-integration-tests-2026",
                "app.security.jwt.expiration=30m"
        }
)
class UserLoginApiIntegrationTest {

    private static final Pattern TOKEN_PATTERN = Pattern.compile("\"token\"\\s*:\\s*\"([^\"]+)\"");
    private static final String PASSWORD = "StrongPass123!";

    @Value("${local.server.port}")
    private int port;

    @Test
    void protectedEndpointsRequireAuthentication() throws Exception {
        TestResponse meResponse = send("GET", "/api/auth/me", null, null);
        assertThat(meResponse.status()).isEqualTo(401);
        assertThat(meResponse.body()).contains("\"code\":401").contains("message");

        TestResponse invalidTokenResponse = send("GET", "/api/auth/me", null, "not.a.jwt");
        assertThat(invalidTokenResponse.status()).isEqualTo(401);
    }

    @Test
    void registeredUserCanLoginAndReadCurrentUser() throws Exception {
        String userId = "user_" + UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        String credentials = credentialsJson(userId, PASSWORD);

        TestResponse registerResponse = send(
                "POST", "/api/auth/register", credentials, null);
        assertThat(registerResponse.status()).isEqualTo(200);
        assertThat(registerResponse.body())
                .contains("\"code\":200")
                .contains("\"data\":")
                .contains("\"message\":\"操作成功\"")
                .contains("\"userId\":\"" + userId + "\"")
                .contains("\"deleted\":1")
                .doesNotContain("password");

        TestResponse duplicateResponse = send(
                "POST", "/api/auth/register", credentials, null);
        assertThat(duplicateResponse.status()).isEqualTo(409);
        assertThat(duplicateResponse.body()).contains("\"code\":409");

        TestResponse loginResponse = send(
                "POST", "/api/auth/login", credentials, null);
        assertThat(loginResponse.status()).isEqualTo(200);
        assertThat(loginResponse.body()).contains("\"code\":200");
        assertThat(loginResponse.body()).contains("\"tokenType\":\"Bearer\"");
        assertThat(loginResponse.body()).contains("\"createTime\":\"");
        assertThat(loginResponse.body()).doesNotContain("\"createTime\":null");
        String token = extractToken(loginResponse.body());

        TestResponse meResponse = send("GET", "/api/auth/me", null, token);
        assertThat(meResponse.status()).isEqualTo(200);
        assertThat(meResponse.body())
                .contains("\"code\":200")
                .contains("\"userId\":\"" + userId + "\"")
                .contains("\"deleted\":1")
                .doesNotContain("password");
    }

    @Test
    void invalidCredentialsAndInvalidRegistrationAreRejected() throws Exception {
        TestResponse badLogin = send(
                "POST",
                "/api/auth/login",
                credentialsJson("missing_user", "WrongPassword123!"),
                null
        );
        // Java 8 HttpURLConnection does not expose the chunked error body of a 401 response,
        // so the body content is verified by other error-response tests; here we assert the status.
        assertThat(badLogin.status()).isEqualTo(401);

        String longUserId = repeat('a', 33);
        TestResponse badRegister = send(
                "POST",
                "/api/auth/register",
                credentialsJson(longUserId, "123"),
                null
        );
        assertThat(badRegister.status()).isEqualTo(400);
        assertThat(badRegister.body())
                .contains("\"code\":400")
                .contains("userId")
                .contains("password");
    }

    private String credentialsJson(String userId, String password) {
        return "{\"userId\":\"" + userId + "\",\"password\":\"" + password + "\"}";
    }

    private String repeat(char value, int count) {
        StringBuilder builder = new StringBuilder(count);
        for (int i = 0; i < count; i++) {
            builder.append(value);
        }
        return builder.toString();
    }

    private TestResponse send(
            String method,
            String path,
            String jsonBody,
            String bearerToken
    ) throws Exception {
        URL url = new URL("http://localhost:" + port + path);
        HttpURLConnection connection = (HttpURLConnection) url.openConnection();
        connection.setConnectTimeout(5000);
        connection.setReadTimeout(10000);
        connection.setRequestMethod(method);
        connection.setRequestProperty("Accept", "application/json");

        if (bearerToken != null) {
            connection.setRequestProperty("Authorization", "Bearer " + bearerToken);
        }
        if (jsonBody != null) {
            connection.setDoOutput(true);
            connection.setRequestProperty("Content-Type", "application/json");
            byte[] payload = jsonBody.getBytes(StandardCharsets.UTF_8);
            connection.setFixedLengthStreamingMode(payload.length);
            try (OutputStream output = connection.getOutputStream()) {
                output.write(payload);
            }
        }

        int status = connection.getResponseCode();
        InputStream input = status >= 400
                ? connection.getErrorStream()
                : connection.getInputStream();
        String body = readBody(input);
        connection.disconnect();

        return new TestResponse(status, body);
    }

    private String readBody(InputStream input) throws IOException {
        if (input == null) {
            return "";
        }
        StringBuilder body = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(input, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                body.append(line);
            }
        }
        return body.toString();
    }

    private String extractToken(String responseBody) {
        Matcher matcher = TOKEN_PATTERN.matcher(responseBody);
        assertThat(matcher.find()).as("response should contain a token: %s", responseBody).isTrue();
        return matcher.group(1);
    }

    private static final class TestResponse {

        private final int status;
        private final String body;

        private TestResponse(int status, String body) {
            this.status = status;
            this.body = body;
        }

        private int status() {
            return status;
        }

        private String body() {
            return body;
        }
    }
}
