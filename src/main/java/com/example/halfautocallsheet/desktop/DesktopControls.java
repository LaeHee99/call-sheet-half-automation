package com.example.halfautocallsheet.desktop;

import java.awt.Desktop;
import java.io.IOException;
import java.net.URI;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.event.EventListener;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@ConditionalOnProperty(name = "intake.desktop.enabled", havingValue = "true")
final class DesktopControls {

    private static final Logger logger = LoggerFactory.getLogger(DesktopControls.class);

    private final ConfigurableApplicationContext context;
    private final boolean autoOpen;

    DesktopControls(ConfigurableApplicationContext context, @Value("${intake.desktop.open-browser:true}") boolean autoOpen) {
        this.context = context;
        this.autoOpen = autoOpen;
    }

    @EventListener(ApplicationReadyEvent.class)
    void openBrowser() {
        var port = context.getEnvironment().getProperty("local.server.port", Integer.class, 8080);
        var address = URI.create("http://127.0.0.1:" + port);
        if (!autoOpen) return;
        try {
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
                Desktop.getDesktop().browse(address);
                return;
            }
        } catch (IOException | UnsupportedOperationException | SecurityException exception) {
            // 서버 실행 자체는 브라우저 자동 실행 여부와 무관하다.
        }
        logger.info("브라우저에서 {} 주소를 여세요.", address);
    }

    @PostMapping(path = "/api/desktop/shutdown", consumes = MediaType.APPLICATION_JSON_VALUE)
    Map<String, String> shutdown() {
        // 응답을 브라우저에 먼저 보낸 뒤 로컬 프로세스를 종료한다.
        CompletableFuture.delayedExecutor(450, TimeUnit.MILLISECONDS)
                .execute(() -> System.exit(SpringApplication.exit(context)));
        return Map.of("status", "stopping");
    }
}
