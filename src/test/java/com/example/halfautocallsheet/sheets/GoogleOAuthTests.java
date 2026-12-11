package com.example.halfautocallsheet.sheets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.Base64;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.Collectors;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpSession;

class GoogleOAuthTests {

    @Test
    void validatesStateAndPkceAndRefreshesOnlyInsideTheSession() throws Exception {
        var requests = new CopyOnWriteArrayList<Map<String, String>>();
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/token", exchange -> {
            try (exchange) {
                var form = parameters(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
                requests.add(form);
                var response = (form.get("grant_type").equals("authorization_code")
                        ? """
                          {"access_token":"test-short-token","refresh_token":"test-retry","expires_in":1}
                          """
                        : """
                          {"access_token":"test-refreshed-token","expires_in":120}
                          """).getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, response.length);
                exchange.getResponseBody().write(response);
            }
        });
        server.start();
        try {
            var oauth = new GoogleOAuth("mock-client", "", URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/token"));
            var session = new MockHttpSession();
            var redirect = URI.create("http://127.0.0.1:8080/api/google/callback");
            var query = parameters(oauth.begin(session, redirect).getRawQuery());
            assertThat(query).containsEntry("code_challenge_method", "S256");
            assertThatThrownBy(() -> oauth.complete(session, "unexpected", "test-code")).isInstanceOf(GoogleProblem.class);
            assertThat(requests).isEmpty();
            oauth.complete(session, query.get("state"), "test-code");
            assertThatThrownBy(() -> oauth.complete(session, query.get("state"), "test-code")).isInstanceOf(GoogleProblem.class);
            var verifier = requests.get(0).get("code_verifier");
            var hash = MessageDigest.getInstance("SHA-256").digest(verifier.getBytes(StandardCharsets.US_ASCII));
            assertThat(query.get("code_challenge")).isEqualTo(Base64.getUrlEncoder().withoutPadding().encodeToString(hash));
            assertThat(requests.get(0)).containsEntry("redirect_uri", redirect.toString()).containsEntry("code", "test-code");
            assertThat(oauth.accessToken(session)).isEqualTo("test-refreshed-token");
            assertThat(requests.get(1)).containsEntry("refresh_token", "test-retry");
            assertThat(oauth.connected(new MockHttpSession())).isFalse();
        } finally {
            server.stop(0);
        }
    }

    private static Map<String, String> parameters(String raw) {
        return Arrays.stream(raw.split("&")).map(item -> item.split("=", 2))
                .collect(Collectors.toMap(parts -> parts[0], parts -> URLDecoder.decode(parts[1], StandardCharsets.UTF_8)));
    }
}
