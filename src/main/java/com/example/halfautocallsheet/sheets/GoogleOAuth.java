package com.example.halfautocallsheet.sheets;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;

import jakarta.servlet.http.HttpSession;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.util.UriComponentsBuilder;

import tools.jackson.databind.JsonNode;

@Component
@ConditionalOnProperty(name = "intake.mode", havingValue = "google")
final class GoogleOAuth {

    private static final String FLOW = GoogleOAuth.class.getName() + ".flow";
    private static final String TOKENS = GoogleOAuth.class.getName() + ".tokens";
    private static final String SCOPE = "https://www.googleapis.com/auth/spreadsheets";
    private final SecureRandom random = new SecureRandom();
    private final RestClient http = GoogleHttp.create();
    private final String clientId;
    private final String clientSecret;
    private final URI tokenEndpoint;

    @Autowired
    GoogleOAuth(@Value("${intake.google.client-id:}") String clientId,
                @Value("${intake.google.client-secret:}") String clientSecret) {
        this(clientId, clientSecret, URI.create("https://oauth2.googleapis.com/token"));
    }

    GoogleOAuth(String clientId, String clientSecret, URI tokenEndpoint) {
        this.clientId = clientId;
        this.clientSecret = clientSecret;
        this.tokenEndpoint = tokenEndpoint;
    }

    boolean configured() {
        return !clientId.isBlank();
    }

    boolean connected(HttpSession session) {
        if (session == null || !(session.getAttribute(TOKENS) instanceof Tokens tokens)) {
            return false;
        }
        return tokens.expiresAt().isAfter(Instant.now()) || !tokens.refreshToken().isBlank();
    }

    URI begin(HttpSession session, URI redirect) {
        if (!configured()) {
            throw new GoogleProblem(HttpStatus.SERVICE_UNAVAILABLE, "구글 OAuth 클라이언트 설정을 확인해 주세요.");
        }
        var flow = new Pending(randomValue(), randomValue(), redirect, Instant.now().plus(Duration.ofMinutes(10)));
        session.setAttribute(FLOW, flow);
        return UriComponentsBuilder.fromUriString("https://accounts.google.com/o/oauth2/v2/auth")
                .queryParam("client_id", clientId)
                .queryParam("redirect_uri", redirect)
                .queryParam("response_type", "code")
                .queryParam("scope", SCOPE)
                .queryParam("state", flow.state())
                .queryParam("code_challenge", challenge(flow.verifier()))
                .queryParam("code_challenge_method", "S256")
                .queryParam("access_type", "offline")
                .queryParam("prompt", "select_account")
                .build().encode().toUri();
    }

    void complete(HttpSession session, String state, String code) {
        if (session == null || !(session.getAttribute(FLOW) instanceof Pending pending)
                || !pending.expiresAt().isAfter(Instant.now()) || !pending.state().equals(state)) {
            throw new GoogleProblem(HttpStatus.BAD_REQUEST, "구글 연결 요청이 만료됐습니다. 다시 연결해 주세요.");
        }
        session.removeAttribute(FLOW);
        if (code == null || code.isBlank()) {
            throw new GoogleProblem(HttpStatus.UNAUTHORIZED, "구글 계정 연결이 완료되지 않았습니다.");
        }
        var form = baseForm("authorization_code");
        form.add("code", code);
        form.add("redirect_uri", pending.redirect().toString());
        form.add("code_verifier", pending.verifier());
        session.setAttribute(TOKENS, requestTokens(form, ""));
    }

    synchronized String accessToken(HttpSession session) {
        if (session == null || !(session.getAttribute(TOKENS) instanceof Tokens tokens)) {
            throw loginRequired();
        }
        if (tokens.expiresAt().isAfter(Instant.now().plusSeconds(30))) {
            return tokens.accessToken();
        }
        if (tokens.refreshToken().isBlank()) {
            forget(session);
            throw loginRequired();
        }
        var form = baseForm("refresh_token");
        form.add("refresh_token", tokens.refreshToken());
        try {
            var refreshed = requestTokens(form, tokens.refreshToken());
            session.setAttribute(TOKENS, refreshed);
            return refreshed.accessToken();
        } catch (GoogleProblem exception) {
            if (exception.status() == HttpStatus.UNAUTHORIZED) {
                forget(session);
            }
            throw exception;
        }
    }

    void forget(HttpSession session) {
        if (session != null) {
            session.removeAttribute(TOKENS);
        }
    }

    private MultiValueMap<String, String> baseForm(String grant) {
        var form = new LinkedMultiValueMap<String, String>();
        form.add("grant_type", grant);
        form.add("client_id", clientId);
        if (!clientSecret.isBlank()) {
            form.add("client_secret", clientSecret);
        }
        return form;
    }

    private Tokens requestTokens(MultiValueMap<String, String> form, String previousRefresh) {
        JsonNode response;
        try {
            response = http.post().uri(tokenEndpoint).contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .body(form).retrieve()
                    .onStatus(status -> status.value() == 400 || status.value() == 401, (request, rejected) -> {
                        throw loginRequired();
                    })
                    .onStatus(status -> !status.is2xxSuccessful(), (request, rejected) -> {
                        throw unavailable();
                    })
                    .body(JsonNode.class);
        } catch (RestClientException exception) {
            throw unavailable();
        }
        var access = response == null ? null : response.path("access_token").stringValue(null);
        long lifetime = response == null ? 0 : response.path("expires_in").asLong(0);
        if (access == null || access.isBlank() || lifetime <= 0) {
            throw unavailable();
        }
        var refresh = response.path("refresh_token").stringValue(null);
        // 토큰은 현재 실행의 브라우저 세션에만 둔다. 설정 파일과 등록 데이터에 기록하지 않는다.
        return new Tokens(access, refresh == null || refresh.isBlank() ? previousRefresh : refresh,
                Instant.now().plusSeconds(lifetime));
    }

    private String randomValue() {
        var bytes = new byte[32];
        random.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static String challenge(String verifier) {
        try {
            return Base64.getUrlEncoder().withoutPadding().encodeToString(
                    MessageDigest.getInstance("SHA-256").digest(verifier.getBytes(StandardCharsets.US_ASCII)));
        } catch (NoSuchAlgorithmException exception) {
            throw new AssertionError(exception);
        }
    }

    private static GoogleProblem loginRequired() {
        return new GoogleProblem(HttpStatus.UNAUTHORIZED, "회사 구글 계정을 연결해 주세요.");
    }

    private static GoogleProblem unavailable() {
        return new GoogleProblem(HttpStatus.BAD_GATEWAY, "구글 계정 연결에 실패했습니다. 잠시 후 다시 시도해 주세요.");
    }

    private record Pending(String state, String verifier, URI redirect, Instant expiresAt) {
    }

    private record Tokens(String accessToken, String refreshToken, Instant expiresAt) {
    }
}
