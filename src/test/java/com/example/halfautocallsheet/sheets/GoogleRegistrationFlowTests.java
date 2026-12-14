package com.example.halfautocallsheet.sheets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import com.example.halfautocallsheet.intake.CandidateOptions;
import com.sun.net.httpserver.HttpServer;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.util.UriComponentsBuilder;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest(classes = GoogleRegistrationFlowTests.Stubs.class,
        properties = {"intake.mode=google", "intake.owners=가상 담당자"})
@DirtiesContext
class GoogleRegistrationFlowTests {

    private static final String TAB = "'2. 고관여후보자 명부'!";

    @Autowired
    WebApplicationContext context;

    @Autowired
    FakeGoogle google;

    @Test
    void connectsValidatesWithoutWritingAndRegistersOnlyOnce() throws Exception {
        var api = MockMvcBuilders.webAppContextSetup(context).build();
        var browser = new MockHttpSession();
        api.perform(get("/api/google/check").session(browser)).andExpect(status().isUnauthorized());
        assertThat(google.headerReads.get()).isZero();

        var start = api.perform(get("/api/google/connect").session(browser)).andExpect(status().isSeeOther())
                .andReturn().getResponse().getHeader("Location");
        var state = UriComponentsBuilder.fromUriString(start).build().getQueryParams().getFirst("state");
        api.perform(get("/api/google/callback").session(browser).param("state", state).param("code", "test-code"))
                .andExpect(redirectedUrl("/?google=connected"));
        api.perform(get("/api/google/session").session(browser)).andExpect(status().isOk())
                .andExpect(jsonPath("$.connected").value(true));

        api.perform(get("/api/google/check").session(browser)).andExpect(status().isOk())
                .andExpect(jsonPath("$.readable").value(true));
        assertThat(google.headerReads.get()).isEqualTo(1);
        assertThat(google.candidateReads.get()).isZero();
        assertThat(google.additions.get()).isZero();

        var request = """
                {"candidateId":"01234567","selections":{"owner":"  직접 입력한 담당자  ","consent":"N","license":"취득 예정"},
                 "conditions":"가상 조건","notes":"가상 메모"}
                """;
        api.perform(post("/api/candidates").session(browser).contentType(MediaType.APPLICATION_JSON).content(request))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.rowNumber").value(6));
        api.perform(post("/api/candidates").session(browser).contentType(MediaType.APPLICATION_JSON).content(request))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.rowNumber").value(6));
        assertThat(google.additions.get()).isEqualTo(1);
        assertThat(google.savedRow.get().path(0).stringValue()).isEqualTo("01234567");
        assertThat(google.savedRow.get().path(3).stringValue()).isEqualTo("직접 입력한 담당자");
        assertThat(google.savedRow.get().path(4).stringValue()).isEqualTo("매칭 대기");
        assertThat(google.savedRow.get().path(5).stringValue()).isEqualTo("GA 탐색");
        assertThat(google.savedRow.get().path(1).isNull()).isTrue();

        google.consentHeader.set("다른 열");
        api.perform(get("/api/google/check").session(browser)).andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.message").value("명부 5행의 머리글을 확인해 주세요. 예상한 열: 정보 전달 동의"));
        assertThat(google.additions.get()).isEqualTo(1);
        assertThat(google.candidateReads.get()).isEqualTo(2);
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class Stubs {

        @Bean
        FakeGoogle fakeGoogle() throws IOException {
            return new FakeGoogle();
        }

        @Bean
        @Primary
        GoogleOAuth fakeOAuth(FakeGoogle google) {
            return new GoogleOAuth("test-client", "", google.origin.resolve("/token"));
        }

        @Bean
        @Primary
        GoogleSheetsGateway fakeSheets(FakeGoogle google, CandidateOptions options) {
            return new GoogleSheetsGateway(google.origin, "test-sheet", 6, 6, options);
        }
    }

    static final class FakeGoogle implements AutoCloseable {

        private final JsonMapper json = JsonMapper.builder().build();
        private final AtomicInteger headerReads = new AtomicInteger();
        private final AtomicInteger candidateReads = new AtomicInteger();
        private final AtomicInteger additions = new AtomicInteger();
        private final AtomicReference<JsonNode> savedRow = new AtomicReference<>();
        private final AtomicReference<String> consentHeader = new AtomicReference<>("정보 전달 동의");
        private final HttpServer server;
        private final URI origin;

        FakeGoogle() throws IOException {
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            origin = URI.create("http://127.0.0.1:" + server.getAddress().getPort());
            server.createContext("/token", exchange -> {
                try (exchange) {
                    exchange.getRequestBody().readAllBytes();
                    var reply = json.writeValueAsBytes(Map.of("access_token", "test-token", "expires_in", 3600));
                    exchange.getResponseHeaders().set("Content-Type", "application/json");
                    exchange.sendResponseHeaders(200, reply.length);
                    exchange.getResponseBody().write(reply);
                }
            });
            server.createContext("/v4/spreadsheets/test-sheet/values/", exchange -> {
                try (exchange) {
                    if (!"Bearer test-token".equals(exchange.getRequestHeaders().getFirst("Authorization"))) {
                        exchange.sendResponseHeaders(401, -1);
                        return;
                    }
                    var range = exchange.getRequestURI().getPath();
                    Object result;
                    if (range.endsWith(TAB + "A5:AG5")) {
                        headerReads.incrementAndGet();
                        result = Map.of("range", TAB + "A5:AG5", "values", List.of(headers()));
                    } else if (range.endsWith(TAB + "A6:A")) {
                        candidateReads.incrementAndGet();
                        var row = savedRow.get();
                        result = row == null ? Map.of("range", TAB + "A6:A")
                                : Map.of("range", TAB + "A6:A", "values", List.of(List.of(row.path(0).stringValue())));
                    } else if (range.endsWith(TAB + "A6:AG6") && exchange.getRequestMethod().equals("GET")) {
                        result = Map.of("range", TAB + "A6:AG6");
                    } else if (range.endsWith(TAB + "A6:AG6") && exchange.getRequestMethod().equals("PUT")) {
                        additions.incrementAndGet();
                        savedRow.set(json.readTree(exchange.getRequestBody()).path("values").path(0));
                        result = Map.of("updatedRows", 1, "updatedRange", TAB + "A6:AG6");
                    } else {
                        exchange.sendResponseHeaders(404, -1);
                        return;
                    }
                    var bytes = json.writeValueAsBytes(result);
                    exchange.getResponseHeaders().set("Content-Type", "application/json");
                    exchange.sendResponseHeaders(200, bytes.length);
                    exchange.getResponseBody().write(bytes);
                }
            });
            server.start();
        }

        private List<String> headers() {
            var headers = new ArrayList<>(Collections.nCopies(33, ""));
            Map.of(0, "후보자ID", 3, "담당자", 4, "매칭 진행 상황", 5, "다음 조치",
                    11, "자격증 여부", 12, "경력 구분", 13, "현재 소속 여부",
                    19, "조건 상세", 25, consentHeader.get(), 29, "기타 메모").forEach(headers::set);
            Map.of(30, "시작 시기", 31, "활동 시간대", 32, "원하는 지원").forEach(headers::set);
            return headers;
        }

        @Override
        public void close() {
            server.stop(0);
        }
    }
}
