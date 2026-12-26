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
                "app.security.jwt.expiration=30m",
                "app.security.bootstrap-admin.enabled=true",
                "app.security.bootstrap-admin.username=admin",
                "app.security.bootstrap-admin.password=TestAdmin123!"
        }
)
class PersonApiIntegrationTest {

    private static final Pattern ID_PATTERN = Pattern.compile("\"id\"\\s*:\\s*(\\d+)");
    private static final Pattern TOKEN_PATTERN = Pattern.compile("\"token\"\\s*:\\s*\"([^\"]+)\"");
    private static final String ADMIN_USERNAME = "admin";
    private static final String ADMIN_PASSWORD = "TestAdmin123!";

    @Value("${local.server.port}")
    private int port;

    @Test
    void protectedEndpointsRequireAuthentication() throws Exception {
        TestResponse listResponse = send("GET", "/api/persons", null, null);
        assertThat(listResponse.status()).isEqualTo(401);
        assertThat(listResponse.body()).contains("\"code\":401").contains("message");

        TestResponse meResponse = send("GET", "/api/auth/me", null, null);
        assertThat(meResponse.status()).isEqualTo(401);

        TestResponse deleteResponse = send("DELETE", "/api/persons/1", null, null);
        assertThat(deleteResponse.status()).isEqualTo(401);

        TestResponse invalidTokenResponse = send("GET", "/api/persons", null, "not.a.jwt");
        assertThat(invalidTokenResponse.status()).isEqualTo(401);
    }

    @Test
    void registeredUserCanReadAndCreateButOnlyAdminCanDelete() throws Exception {
        String username = "user_" + UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        String password = "StrongPass123!";
        String credentials = credentialsJson(username, password);

        TestResponse registerResponse = send(
                "POST", "/api/auth/register", credentials, null);
        assertThat(registerResponse.status()).isEqualTo(200);
        assertThat(registerResponse.body())
                .contains("\"code\":200")
                .contains("\"data\":")
                .contains("\"message\":\"操作成功\"")
                .contains("\"username\":\"" + username + "\"")
                .contains("\"role\":\"USER\"")
                .doesNotContain("password");

        TestResponse duplicateResponse = send(
                "POST", "/api/auth/register", credentials, null);
        assertThat(duplicateResponse.status()).isEqualTo(409);

        TestResponse loginResponse = send(
                "POST", "/api/auth/login", credentials, null);
        assertThat(loginResponse.status()).isEqualTo(200);
        assertThat(loginResponse.body()).contains("\"code\":200");
        assertThat(loginResponse.body()).contains("\"tokenType\":\"Bearer\"");
        assertThat(loginResponse.body()).doesNotContain("\"createdAt\":null");
        String userToken = extractToken(loginResponse.body());

        TestResponse meResponse = send("GET", "/api/auth/me", null, userToken);
        assertThat(meResponse.status()).isEqualTo(200);
        assertThat(meResponse.body())
                .contains("\"code\":200")
                .contains(username)
                .contains("\"role\":\"USER\"");

        TestResponse createResponse = send(
                "POST",
                "/api/persons",
                "{\"name\":\"Secure Alice\",\"bio\":\"created by a JWT user\"}",
                userToken
        );
        assertThat(createResponse.status()).isEqualTo(200);
        assertThat(createResponse.body()).contains("\"code\":200").contains("Secure Alice");
        long personId = extractId(createResponse.body());

        TestResponse getResponse = send(
                "GET", "/api/persons/" + personId, null, userToken);
        assertThat(getResponse.status()).isEqualTo(200);
        assertThat(getResponse.body()).contains("\"code\":200");
        assertThat(getResponse.body()).contains("created by a JWT user");
        assertThat(getResponse.body()).contains("\"createdAt\":\"");
        assertThat(getResponse.body()).doesNotContain("\"createdAt\":null");

        TestResponse searchResponse = send(
                "GET", "/api/persons?keyword=secure", null, userToken);
        assertThat(searchResponse.status()).isEqualTo(200);
        assertThat(searchResponse.body()).contains("\"code\":200").contains("Secure Alice");

        TestResponse invalidPersonResponse = send(
                "POST",
                "/api/persons",
                "{\"name\":\"   \",\"bio\":\"invalid\"}",
                userToken
        );
        assertThat(invalidPersonResponse.status()).isEqualTo(400);
        assertThat(invalidPersonResponse.body()).contains("\"code\":400").contains("name");

        TestResponse userDeleteResponse = send(
                "DELETE", "/api/persons/" + personId, null, userToken);
        assertThat(userDeleteResponse.status()).isEqualTo(403);
        assertThat(userDeleteResponse.body()).contains("\"code\":403").contains("权限不足");

        String adminToken = login(ADMIN_USERNAME, ADMIN_PASSWORD);
        TestResponse adminDeleteResponse = send(
                "DELETE", "/api/persons/" + personId, null, adminToken);
        assertThat(adminDeleteResponse.status()).isEqualTo(200);
        assertThat(adminDeleteResponse.body()).contains("\"code\":200");

        TestResponse missingResponse = send(
                "GET", "/api/persons/" + personId, null, adminToken);
        assertThat(missingResponse.status()).isEqualTo(404);
        assertThat(missingResponse.body()).contains("\"code\":404");
    }

    @Test
    void invalidCredentialsAndInvalidRegistrationAreRejected() throws Exception {
        TestResponse badLogin = send(
                "POST",
                "/api/auth/login",
                credentialsJson(ADMIN_USERNAME, "WrongPassword123!"),
                null
        );
        // Java 8 HttpURLConnection does not expose the chunked error body of a 401 response,
        // so the body content is verified by other error-response tests; here we assert the status.
        assertThat(badLogin.status()).isEqualTo(401);

        TestResponse badRegister = send(
                "POST",
                "/api/auth/register",
                credentialsJson("ab", "123"),
                null
        );
        assertThat(badRegister.status()).isEqualTo(400);
        assertThat(badRegister.body()).contains("\"code\":400").contains("username").contains("password");
    }

    private String login(String username, String password) throws Exception {
        TestResponse response = send(
                "POST", "/api/auth/login", credentialsJson(username, password), null);
        assertThat(response.status()).isEqualTo(200);
        return extractToken(response.body());
    }

    private String credentialsJson(String username, String password) {
        return "{\"username\":\"" + username + "\",\"password\":\"" + password + "\"}";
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

    private long extractId(String responseBody) {
        Matcher matcher = ID_PATTERN.matcher(responseBody);
        assertThat(matcher.find()).as("response should contain an id: %s", responseBody).isTrue();
        return Long.parseLong(matcher.group(1));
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
