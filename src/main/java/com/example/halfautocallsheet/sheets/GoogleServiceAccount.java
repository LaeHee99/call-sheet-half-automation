package com.example.halfautocallsheet.sheets;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.List;

import com.google.auth.oauth2.ServiceAccountCredentials;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "intake.mode", havingValue = "google")
final class GoogleServiceAccount {

    private static final URI TOKEN_ENDPOINT = URI.create("https://oauth2.googleapis.com/token");
    private static final String SCOPE = "https://www.googleapis.com/auth/spreadsheets";

    private final String keyFile;
    private ServiceAccountCredentials credentials;

    GoogleServiceAccount(@Value("${intake.google.service-account-key-file:}") String keyFile) {
        this.keyFile = keyFile.strip();
    }

    boolean enabled() {
        return !keyFile.isEmpty();
    }

    boolean configured() {
        try {
            return enabled() && Files.isRegularFile(Path.of(keyFile)) && Files.isReadable(Path.of(keyFile));
        } catch (InvalidPathException exception) {
            return false;
        }
    }

    synchronized String accessToken() {
        if (credentials == null) {
            try (var key = Files.newInputStream(Path.of(keyFile))) {
                // 키에 기록된 주소 대신 Google의 고정 토큰 주소를 사용한다.
                credentials = ServiceAccountCredentials.fromStream(key).toBuilder()
                        .setTokenServerUri(TOKEN_ENDPOINT)
                        .setScopes(List.of(SCOPE))
                        .build();
            } catch (IOException | IllegalArgumentException exception) {
                throw new GoogleProblem(HttpStatus.SERVICE_UNAVAILABLE, "서비스 계정 JSON 키 파일을 확인해 주세요.");
            }
        }
        try {
            credentials.refreshIfExpired();
            return credentials.getAccessToken().getTokenValue();
        } catch (IOException exception) {
            throw new GoogleProblem(HttpStatus.BAD_GATEWAY, "구글 서비스 계정 인증에 실패했습니다. 키 설정을 확인해 주세요.");
        }
    }

    synchronized void forget() {
        credentials = null;
    }
}
