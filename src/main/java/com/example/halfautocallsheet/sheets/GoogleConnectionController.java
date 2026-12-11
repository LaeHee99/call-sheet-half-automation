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

    GoogleConnectionController(GoogleOAuth oauth) {
        this.oauth = oauth;
    }

    @GetMapping("/session")
    SessionStatus status(HttpServletRequest request) {
        return new SessionStatus(oauth.configured(), oauth.connected(request.getSession(false)));
    }

    @GetMapping("/connect")
    ResponseEntity<Void> connect(HttpServletRequest request) {
        var redirect = URI.create("http://" + request.getServerName() + ":" + request.getLocalPort() + "/api/google/callback");
        return redirect(oauth.begin(request.getSession(), redirect));
    }

    @GetMapping("/callback")
    ResponseEntity<Void> callback(HttpServletRequest request, @RequestParam(required = false) String state,
                                  @RequestParam(required = false) String code) {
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

    record SessionStatus(boolean configured, boolean connected) {
    }
}
