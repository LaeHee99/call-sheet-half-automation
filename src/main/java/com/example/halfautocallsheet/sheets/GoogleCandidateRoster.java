package com.example.halfautocallsheet.sheets;

import java.net.URI;

import com.example.halfautocallsheet.intake.CandidateOptions;
import com.example.halfautocallsheet.intake.CandidateRegistration;
import com.example.halfautocallsheet.intake.CandidateRoster;

import jakarta.servlet.http.HttpServletRequest;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "intake.mode", havingValue = "google")
final class GoogleCandidateRoster implements CandidateRoster {

    private final GoogleSheetsGateway sheets;
    private final GoogleOAuth oauth;
    private final HttpServletRequest request;

    GoogleCandidateRoster(@Value("${intake.google.spreadsheet-id:}") String spreadsheetId,
                          CandidateOptions options, GoogleOAuth oauth, HttpServletRequest request) {
        this.sheets = new GoogleSheetsGateway(URI.create("https://sheets.googleapis.com"), spreadsheetId.strip(), options);
        this.oauth = oauth;
        this.request = request;
    }

    @Override
    public String mode() {
        return "google";
    }

    @Override
    public Result register(CandidateRegistration candidate) {
        if (!sheets.configured() || !oauth.configured()) {
            throw new GoogleProblem(HttpStatus.SERVICE_UNAVAILABLE, "구글 시트 ID와 OAuth 설정을 확인해 주세요.");
        }
        var session = request.getSession(false);
        String token = oauth.accessToken(session);
        try {
            return sheets.register(candidate, token);
        } catch (GoogleProblem exception) {
            if (exception.status() == HttpStatus.UNAUTHORIZED) oauth.forget(session);
            throw exception;
        }
    }
}
