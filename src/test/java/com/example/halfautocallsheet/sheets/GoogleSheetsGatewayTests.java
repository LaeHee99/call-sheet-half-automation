package com.example.halfautocallsheet.sheets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.InetSocketAddress;
import java.net.URI;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import com.example.halfautocallsheet.intake.CandidateOptions;
import com.example.halfautocallsheet.intake.CandidateRegistration;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class GoogleSheetsGatewayTests {

    private static final String TAB = "'2. 고관여후보자 명부'!";
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Test
    void fillsTheFirstPreparedEmptyRowAndSkipsOccupiedRowsAndDuplicates() throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        var sent = new AtomicReference<JsonNode>();
        var prior = new AtomicReference<Object>();
        var availableRow = new AtomicReference<List<String>>(List.of("", "=IF(A9=\"\",\"\",A9)", "=IF(A9=\"\",\"\",A9)"));
        var options = new CandidateOptions("가상 담당자");
        var headers = new ArrayList<>(Collections.nCopies(33, ""));
        Map.of(0, "후보자ID(전화번호 뒷 8자리)", 3, "담당자", 4, "매칭 진행 상황", 5, "다음 조치",
                11, "자격증 여부", 12, "경력 구분", 13, "현재 소속 여부",
                19, "조건 상세", 25, "정보 전달 동의", 29, "기타 메모").forEach(headers::set);
        Map.of(30, "시작 시기", 31, "활동 시간대", 32, "원하는 지원").forEach(headers::set);
        server.createContext("/v4/spreadsheets/synthetic/values/", exchange -> {
            try (exchange) {
                if (!"Bearer synthetic-auth".equals(exchange.getRequestHeaders().getFirst("Authorization"))) {
                    exchange.sendResponseHeaders(401, -1);
                    return;
                }
                var range = exchange.getRequestURI().getPath();
                Object response;
                if (range.endsWith(TAB + "A5:AG5")) {
                    response = Map.of("range", TAB + "A5:AG5", "values", List.of(headers));
                } else if (range.endsWith(TAB + "A6:A")) {
                    var id = prior.get();
                    response = id == null ? Map.of("range", TAB + "A6:A")
                            : Map.of("range", TAB + "A6:A", "values", List.of(List.of(), List.of(id)));
                } else if (range.endsWith(TAB + "A7:AG9") && "GET".equals(exchange.getRequestMethod())
                        && exchange.getRequestURI().getQuery().contains("valueRenderOption=FORMULA")) {
                    response = Map.of("range", TAB + "A7:AG9", "values", List.of(
                            List.of("12345678"), List.of("", "", "", "작성 중인 행"), availableRow.get()));
                } else if (range.endsWith(TAB + "A9:AG9") && "PUT".equals(exchange.getRequestMethod())
                        && exchange.getRequestURI().getQuery().contains("valueInputOption=RAW")) {
                    var row = JSON.readTree(exchange.getRequestBody()).path("values").path(0);
                    sent.set(row);
                    response = Map.of("updatedRows", 1, "updatedRange", TAB + "A9:AF9");
                } else {
                    exchange.sendResponseHeaders(404, -1);
                    return;
                }
                var bytes = JSON.writeValueAsBytes(response);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, bytes.length);
                exchange.getResponseBody().write(bytes);
            }
        });
        server.start();
        try {
            var gateway = new GoogleSheetsGateway(URI.create("http://127.0.0.1:" + server.getAddress().getPort()),
                    "synthetic", 7, 9, options);
            var row = new CandidateRegistration("01234567",
                    Map.of("owner", "가상 담당자", "license", "미보유", "hours", "평일 저녁", "consent", "N"),
                    "재택 선호", "가상 메모");

            var added = gateway.register(row, "synthetic-auth");
            assertThat(added.created()).isTrue();
            assertThat(added.rowNumber()).isEqualTo(9);
            var cells = sent.get();
            assertThat(cells.path(0).stringValue()).isEqualTo("01234567");
            assertThat(cells.path(3).stringValue()).isEqualTo("가상 담당자");
            assertThat(cells.path(4).stringValue()).isEqualTo("매칭 대기");
            assertThat(cells.path(5).stringValue()).isEqualTo("GA 탐색");
            assertThat(cells.path(11).stringValue()).isEqualTo("미보유");
            assertThat(cells.path(19).stringValue()).isEqualTo("재택 선호");
            assertThat(cells.path(25).stringValue()).isEqualTo("N");
            assertThat(cells.path(29).stringValue()).isEqualTo("가상 메모");
            assertThat(cells.path(31).stringValue()).isEqualTo("평일 저녁");
            for (int index = 0; index < cells.size(); index++) {
                if (!List.of(0, 3, 4, 5, 11, 19, 25, 29, 31).contains(index)) {
                    assertThat(cells.path(index).isNull()).as("protected or unfilled column %d", index).isTrue();
                }
            }

            sent.set(null);
            prior.set(1234567);
            var duplicate = gateway.register(row, "synthetic-auth");
            assertThat(duplicate.created()).isFalse();
            assertThat(duplicate.rowNumber()).isEqualTo(7);
            assertThat(sent.get()).isNull();

            prior.set(null);
            // 빈 값으로 보이는 수식도 직접 입력 열에 있으면 그 행을 사용하지 않는다.
            availableRow.set(List.of("", "", "", "=IF(TRUE,\"\",\"\")"));
            assertThatThrownBy(() -> gateway.register(row, "synthetic-auth")).hasMessageContaining("빈 행이 없습니다");
            assertThat(sent.get()).isNull();

            var unconfigured = new GoogleSheetsGateway(
                    URI.create("http://127.0.0.1:" + server.getAddress().getPort()), "synthetic", 6, 0, options);
            assertThatThrownBy(() -> unconfigured.register(row, "synthetic-auth")).hasMessageContaining("등록 행 범위");
            assertThat(sent.get()).isNull();

            headers.set(25, "잘못된 열");
            assertThatThrownBy(() -> gateway.register(row, "synthetic-auth")).hasMessageContaining("정보 전달 동의");
            assertThat(sent.get()).isNull();
        } finally {
            server.stop(0);
        }
    }
}
