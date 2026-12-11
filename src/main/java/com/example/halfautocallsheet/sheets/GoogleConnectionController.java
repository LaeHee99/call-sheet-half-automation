package com.example.halfautocallsheet.sheets;

import java.net.URI;

import jakarta.servlet.http.HttpServletRequest;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/google")
@ConditionalOnProperty(name = "intake.mode", havingValue = "google")
final class GoogleConnectionController {

    private final GoogleOAuth oauth;

    private final GoogleCandidateRoster roster;

    GoogleConnectionController(GoogleOAuth oauth, GoogleCandidateRoster roster) {
        this.oauth = oauth;
        this.roster = roster;
    }

    @GetMapping("/session")
    SessionStatus status(HttpServletRequest request) {
        boolean loginRequired = roster.requiresLogin();
        boolean configured = roster.configured();
        return new SessionStatus(configured, configured && (!loginRequired || oauth.connected(request.getSession(false))),
                loginRequired);
    }

    @GetMapping("/check")
    ConnectionCheck check() {
        // 머리글만 읽어 연결을 확인한다. 후보자 행을 조회하거나 추가하지 않는다.
        roster.verifyConnection();
        return new ConnectionCheck(true);
    }

    @GetMapping("/connect")
    ResponseEntity<Void> connect(HttpServletRequest request) {
        if (!roster.requiresLogin()) return redirect(URI.create("/"));
        if (!roster.configured()) {
            throw new GoogleProblem(HttpStatus.SERVICE_UNAVAILABLE, "구글 시트 ID와 OAuth 설정을 확인해 주세요.");
        }
        var redirect = URI.create("http://" + request.getServerName() + ":" + request.getLocalPort() + "/api/google/callback");
        return redirect(oauth.begin(request.getSession(), redirect));
    }

    @GetMapping("/callback")
    ResponseEntity<Void> callback(HttpServletRequest request, @RequestParam(required = false) String state,
                                  @RequestParam(required = false) String code) {
        if (!roster.requiresLogin()) return redirect(URI.create("/"));
        try {
            oauth.complete(request.getSession(false), state, code);
            // 로그인 직전 세션은 유지하되 새 식별자를 발급한다.
            request.changeSessionId();
            return redirect(URI.create("/?google=connected"));
        } catch (GoogleProblem exception) {
            return redirect(URI.create("/?google=failed"));
        }
    }

    private static ResponseEntity<Void> redirect(URI location) {
        return ResponseEntity.status(HttpStatus.SEE_OTHER).location(location).build();
    }

    record ConnectionCheck(boolean readable) {
    }

    record SessionStatus(boolean configured, boolean connected, boolean loginRequired) {
    }
}
