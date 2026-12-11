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
    private final GoogleServiceAccount serviceAccount;
    private final HttpServletRequest request;

    GoogleCandidateRoster(GoogleSheetsGateway sheets, GoogleOAuth oauth, GoogleServiceAccount serviceAccount,
                          HttpServletRequest request) {
        this.sheets = sheets;
        this.oauth = oauth;
        this.serviceAccount = serviceAccount;
        this.request = request;
    }

    @Override
    public String mode() {
        return "google";
    }

    boolean configured() {
        return sheets.configured() && (requiresLogin() ? oauth.configured() : serviceAccount.configured());
    }

    boolean requiresLogin() {
        return !serviceAccount.enabled();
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
            throw new GoogleProblem(HttpStatus.SERVICE_UNAVAILABLE, requiresLogin()
                    ? "구글 시트 ID와 OAuth 설정을 확인해 주세요."
                    : "구글 시트 ID와 서비스 계정 키 파일 설정을 확인해 주세요.");
        }
        if (!requiresLogin()) {
            try {
                return operation.apply(serviceAccount.accessToken());
            } catch (GoogleProblem exception) {
                if (exception.status() == HttpStatus.UNAUTHORIZED) {
                    serviceAccount.forget();
                    throw new GoogleProblem(HttpStatus.BAD_GATEWAY, "구글 서비스 계정 인증을 다시 확인해 주세요.");
                }
                throw exception;
            }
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
