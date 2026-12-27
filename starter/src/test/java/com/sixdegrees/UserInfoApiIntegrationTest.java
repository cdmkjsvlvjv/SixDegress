package com.sixdegrees;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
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
                "app.upload.dir=target/test-uploads"
        }
)
class UserInfoApiIntegrationTest {

    private static final Pattern TOKEN_PATTERN = Pattern.compile("\"token\"\\s*:\\s*\"([^\"]+)\"");
    private static final Pattern ID_PATTERN = Pattern.compile("\"id\"\\s*:\\s*(\\d+)");
    private static final Pattern USER_PROFILE_PATTERN =
            Pattern.compile("\"userProfile\"\\s*:\\s*\"([^\"]+)\"");
    private static final String PASSWORD = "StrongPass123!";
    private static final String NEW_PASSWORD = "NewStrongPass123!";
    private static final byte[] PNG_BYTES = Base64.getDecoder().decode(
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg=="
    );

    @Value("${local.server.port}")
    private int port;

    @Test
    void userInfoEndpointsRequireAuthentication() throws Exception {
        TestResponse editResponse = postJson(
                "/api/user-info/editUserInfo",
                "{\"userName\":\"Alice\",\"userGender\":0}",
                null
        );
        assertThat(editResponse.status()).isEqualTo(401);

        TestResponse passwordResponse = postJson(
                "/api/user-info/changeLoginPassword",
                "{\"userId\":\"alice\",\"password\":\"NewStrongPass123!\"}",
                null
        );
        assertThat(passwordResponse.status()).isEqualTo(401);

        RawResponse getResponse = getRaw("/api/user-info/getUserInfo?userId=1");
        assertThat(getResponse.status()).isEqualTo(401);
    }

    @Test
    void userCanGetOwnInfoAndMissingRecordIsCreated() throws Exception {
        TestSession session = registerAndLogin();
        String path = "/api/user-info/getUserInfo?userId=" + session.numericId;

        RawResponse initialResponse = getRaw(path, session.token);
        assertThat(initialResponse.status()).isEqualTo(200);
        String initialBody = new String(initialResponse.body(), StandardCharsets.UTF_8);
        assertThat(initialBody)
                .contains("\"code\":200")
                .contains("\"userId\":" + session.numericId)
                .contains("\"userName\":\"" + session.numericId + "\"")
                .contains("\"userGender\":2")
                .contains("\"userSignature\":\"伟大无需多言\"")
                .contains("\"userProfile\":\"\"")
                .contains("\"money\":0.00")
                .contains("\"createTime\":\"")
                .doesNotContain("\"createTime\":null");

        TestResponse editResponse = postJson(
                "/api/user-info/editUserInfo",
                "{\"userName\":\"Alice\",\"userGender\":1,\"userSignature\":\"hi\"}",
                session.token
        );
        assertThat(editResponse.status()).isEqualTo(200);

        RawResponse updatedResponse = getRaw(path, session.token);
        assertThat(updatedResponse.status()).isEqualTo(200);
        assertThat(new String(updatedResponse.body(), StandardCharsets.UTF_8))
                .contains("\"userName\":\"Alice\"")
                .contains("\"userGender\":1")
                .contains("\"userSignature\":\"hi\"");

        RawResponse forbiddenResponse = getRaw(
                "/api/user-info/getUserInfo?userId=" + (session.numericId + 1000L),
                session.token
        );
        assertThat(forbiddenResponse.status()).isEqualTo(403);

        RawResponse missingParameterResponse = getRaw("/api/user-info/getUserInfo", session.token);
        assertThat(missingParameterResponse.status()).isEqualTo(400);
    }

    @Test
    void registeredUserCanCreateAndEditUserInfo() throws Exception {
        TestSession session = registerAndLogin();

        TestResponse createResponse = postJson(
                "/api/user-info/editUserInfo",
                "{\"userName\":\"Alice\",\"userGender\":2,\"userSignature\":\"hello\"}",
                session.token
        );
        assertThat(createResponse.status()).isEqualTo(200);
        assertThat(createResponse.body())
                .contains("\"code\":200")
                .contains("\"userId\":" + session.numericId)
                .contains("\"userName\":\"Alice\"")
                .contains("\"userGender\":2")
                .contains("\"userSignature\":\"hello\"")
                .contains("\"createTime\":\"")
                .doesNotContain("\"createTime\":null");

        TestResponse updateResponse = postJson(
                "/api/user-info/editUserInfo",
                "{\"userName\":\"Alice2\",\"userGender\":1,\"userSignature\":\"updated\"}",
                session.token
        );
        assertThat(updateResponse.status()).isEqualTo(200);
        assertThat(updateResponse.body())
                .contains("\"userName\":\"Alice2\"")
                .contains("\"userGender\":1")
                .contains("\"userSignature\":\"updated\"");

        TestResponse invalidGenderResponse = postJson(
                "/api/user-info/editUserInfo",
                "{\"userName\":\"Alice3\",\"userGender\":9}",
                session.token
        );
        assertThat(invalidGenderResponse.status()).isEqualTo(400);

        TestResponse missingNameResponse = postJson(
                "/api/user-info/editUserInfo",
                "{\"userGender\":0}",
                session.token
        );
        assertThat(missingNameResponse.status()).isEqualTo(400);
    }

    @Test
    void userCanUploadOwnProfileImage() throws Exception {
        TestSession session = registerAndLogin();
        String boundary = "----SixDegreesBoundary" + UUID.randomUUID().toString().replace("-", "");

        TestResponse uploadResponse = postMultipart(
                "/api/user-info/editUserProfile",
                boundary,
                multipartBody(boundary, session.numericId, "avatar.png", "image/png", PNG_BYTES),
                session.token
        );
        assertThat(uploadResponse.status()).isEqualTo(200);
        assertThat(uploadResponse.body())
                .contains("\"code\":200")
                .contains("\"userName\":\"" + session.numericId + "\"")
                .contains("\"userProfile\":\"/uploads/avatars/");

        String profileUrl = extractGroup(USER_PROFILE_PATTERN, uploadResponse.body());
        RawResponse imageResponse = getRaw(profileUrl);
        assertThat(imageResponse.status()).isEqualTo(200);
        assertThat(imageResponse.body()).isEqualTo(PNG_BYTES);

        RawResponse infoResponse = getRaw(
                "/api/user-info/getUserInfo?userId=" + session.numericId,
                session.token
        );
        assertThat(infoResponse.status()).isEqualTo(200);
        assertThat(new String(infoResponse.body(), StandardCharsets.UTF_8))
                .contains("\"userProfile\":\"" + profileUrl + "\"");

        TestResponse forbiddenResponse = postMultipart(
                "/api/user-info/editUserProfile",
                boundary,
                multipartBody(boundary, session.numericId + 1000L, "avatar.png", "image/png", PNG_BYTES),
                session.token
        );
        assertThat(forbiddenResponse.status()).isEqualTo(403);

        TestResponse invalidImageResponse = postMultipart(
                "/api/user-info/editUserProfile",
                boundary,
                multipartBody(
                        boundary,
                        session.numericId,
                        "avatar.png",
                        "image/png",
                        "not-a-png".getBytes(StandardCharsets.UTF_8)
                ),
                session.token
        );
        assertThat(invalidImageResponse.status()).isEqualTo(400);
    }

    @Test
    void userCanChangeOwnPassword() throws Exception {
        TestSession session = registerAndLogin();

        TestResponse mismatchResponse = postJson(
                "/api/user-info/changeLoginPassword",
                "{\"userId\":\"someone_else\",\"password\":\"" + NEW_PASSWORD + "\"}",
                session.token
        );
        assertThat(mismatchResponse.status()).isEqualTo(403);

        TestResponse weakPasswordResponse = postJson(
                "/api/user-info/changeLoginPassword",
                "{\"userId\":\"" + session.userId + "\",\"password\":\"123\"}",
                session.token
        );
        assertThat(weakPasswordResponse.status()).isEqualTo(400);

        TestResponse changeResponse = postJson(
                "/api/user-info/changeLoginPassword",
                "{\"userId\":\"" + session.userId + "\",\"password\":\"" + NEW_PASSWORD + "\"}",
                session.token
        );
        assertThat(changeResponse.status()).isEqualTo(200);
        assertThat(changeResponse.body())
                .contains("\"code\":200")
                .contains("\"userId\":\"" + session.userId + "\"")
                .doesNotContain("password");

        TestResponse oldPasswordLogin = postJson(
                "/api/auth/login",
                credentialsJson(session.userId, PASSWORD),
                null
        );
        assertThat(oldPasswordLogin.status()).isEqualTo(401);

        TestResponse newPasswordLogin = postJson(
                "/api/auth/login",
                credentialsJson(session.userId, NEW_PASSWORD),
                null
        );
        assertThat(newPasswordLogin.status()).isEqualTo(200);
        assertThat(newPasswordLogin.body()).contains("\"code\":200");
    }

    private TestSession registerAndLogin() throws Exception {
        String userId = "user_" + UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        String credentials = credentialsJson(userId, PASSWORD);

        TestResponse registerResponse = postJson("/api/auth/register", credentials, null);
        assertThat(registerResponse.status()).isEqualTo(200);
        long numericId = Long.parseLong(extractGroup(ID_PATTERN, registerResponse.body()));

        TestResponse loginResponse = postJson("/api/auth/login", credentials, null);
        assertThat(loginResponse.status()).isEqualTo(200);
        String token = extractGroup(TOKEN_PATTERN, loginResponse.body());

        return new TestSession(userId, numericId, token);
    }

    private String credentialsJson(String userId, String password) {
        return "{\"userId\":\"" + userId + "\",\"password\":\"" + password + "\"}";
    }

    private byte[] multipartBody(
            String boundary,
            long userId,
            String fileName,
            String contentType,
            byte[] imageBytes
    ) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        writeAscii(output, "--" + boundary + "\r\n");
        writeAscii(output, "Content-Disposition: form-data; name=\"userId\"\r\n\r\n");
        writeAscii(output, userId + "\r\n");
        writeAscii(output, "--" + boundary + "\r\n");
        writeAscii(output, "Content-Disposition: form-data; name=\"image\"; filename=\"" + fileName + "\"\r\n");
        writeAscii(output, "Content-Type: " + contentType + "\r\n\r\n");
        output.write(imageBytes);
        writeAscii(output, "\r\n--" + boundary + "--\r\n");
        return output.toByteArray();
    }

    private void writeAscii(ByteArrayOutputStream output, String value) {
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        output.write(bytes, 0, bytes.length);
    }

    private TestResponse postJson(String path, String jsonBody, String bearerToken) throws Exception {
        HttpURLConnection connection = openConnection(path, "POST");
        connection.setRequestProperty("Content-Type", "application/json");
        if (bearerToken != null) {
            connection.setRequestProperty("Authorization", "Bearer " + bearerToken);
        }
        writeAndSend(connection, jsonBody.getBytes(StandardCharsets.UTF_8));
        return readJsonResponse(connection);
    }

    private TestResponse postMultipart(
            String path,
            String boundary,
            byte[] multipartBody,
            String bearerToken
    ) throws Exception {
        HttpURLConnection connection = openConnection(path, "POST");
        connection.setRequestProperty("Content-Type", "multipart/form-data; boundary=" + boundary);
        if (bearerToken != null) {
            connection.setRequestProperty("Authorization", "Bearer " + bearerToken);
        }
        writeAndSend(connection, multipartBody);
        return readJsonResponse(connection);
    }

    private RawResponse getRaw(String path) throws Exception {
        return getRaw(path, null);
    }

    private RawResponse getRaw(String path, String bearerToken) throws Exception {
        HttpURLConnection connection = openConnection(path, "GET");
        if (bearerToken != null) {
            connection.setRequestProperty("Authorization", "Bearer " + bearerToken);
        }
        int status = connection.getResponseCode();
        InputStream input = status >= 400
                ? connection.getErrorStream()
                : connection.getInputStream();
        byte[] body = readBytes(input);
        connection.disconnect();
        return new RawResponse(status, body);
    }

    private HttpURLConnection openConnection(String path, String method) throws IOException {
        URL url = new URL("http://localhost:" + port + path);
        HttpURLConnection connection = (HttpURLConnection) url.openConnection();
        connection.setConnectTimeout(5000);
        connection.setReadTimeout(10000);
        connection.setRequestMethod(method);
        connection.setRequestProperty("Accept", "application/json");
        return connection;
    }

    private void writeAndSend(HttpURLConnection connection, byte[] payload) throws IOException {
        connection.setDoOutput(true);
        connection.setFixedLengthStreamingMode(payload.length);
        try (OutputStream output = connection.getOutputStream()) {
            output.write(payload);
        }
    }

    private TestResponse readJsonResponse(HttpURLConnection connection) throws IOException {
        int status = connection.getResponseCode();
        InputStream input = status >= 400
                ? connection.getErrorStream()
                : connection.getInputStream();
        String body = readBody(input);
        connection.disconnect();
        return new TestResponse(status, body);
    }

    private String readBody(InputStream input) throws IOException {
        return input == null ? "" : new String(readBytes(input), StandardCharsets.UTF_8);
    }

    private byte[] readBytes(InputStream input) throws IOException {
        if (input == null) {
            return new byte[0];
        }
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        try (InputStream stream = input) {
            byte[] buffer = new byte[4096];
            int read;
            while ((read = stream.read(buffer)) != -1) {
                output.write(buffer, 0, read);
            }
        }
        return output.toByteArray();
    }

    private String extractGroup(Pattern pattern, String body) {
        Matcher matcher = pattern.matcher(body);
        assertThat(matcher.find()).as("response should match %s: %s", pattern, body).isTrue();
        return matcher.group(1);
    }

    private static final class TestSession {

        private final String userId;
        private final long numericId;
        private final String token;

        private TestSession(String userId, long numericId, String token) {
            this.userId = userId;
            this.numericId = numericId;
            this.token = token;
        }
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

    private static final class RawResponse {

        private final int status;
        private final byte[] body;

        private RawResponse(int status, byte[] body) {
            this.status = status;
            this.body = body;
        }

        private int status() {
            return status;
        }

        private byte[] body() {
            return body;
        }
    }
}
