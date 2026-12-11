package com.example.halfautocallsheet.sheets;

import java.util.function.Function;

import com.example.halfautocallsheet.intake.CandidateRegistration;
import com.example.halfautocallsheet.intake.CandidateRoster;

import jakarta.servlet.http.HttpServletRequest;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "intake.mode", havingValue = "google")
final class GoogleCandidateRoster implements CandidateRoster {

    private final GoogleSheetsGateway sheets;
    private final GoogleOAuth oauth;
    private final HttpServletRequest request;

    GoogleCandidateRoster(GoogleSheetsGateway sheets, GoogleOAuth oauth, HttpServletRequest request) {
        this.sheets = sheets;
        this.oauth = oauth;
        this.request = request;
    }

    @Override
    public String mode() {
        return "google";
    }

    boolean configured() {
        return sheets.configured() && oauth.configured();
    }

    @Override
    public Result register(CandidateRegistration candidate) {
        return withToken(token -> sheets.register(candidate, token));
    }

    void verifyConnection() {
        withToken(token -> {
            sheets.verifyConnection(token);
            return null;
        });
    }

    private <T> T withToken(Function<String, T> operation) {
        if (!configured()) {
            throw new GoogleProblem(HttpStatus.SERVICE_UNAVAILABLE, "구글 시트 ID와 OAuth 설정을 확인해 주세요.");
        }
        var session = request.getSession(false);
        String token = oauth.accessToken(session);
        try {
            return operation.apply(token);
        } catch (GoogleProblem exception) {
            if (exception.status() == HttpStatus.UNAUTHORIZED) oauth.forget(session);
            throw exception;
        }
    }
}
