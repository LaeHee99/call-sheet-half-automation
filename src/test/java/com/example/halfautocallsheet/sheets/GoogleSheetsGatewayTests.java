package com.example.halfautocallsheet.sheets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.InetSocketAddress;
import java.net.URI;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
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
        var growth = new AtomicReference<JsonNode>();
        var templateReady = new AtomicBoolean();
        var expansionFull = new AtomicBoolean();
        var gridRows = new AtomicInteger(50);
        var prior = new AtomicReference<Object>();
        var availableRow = new AtomicReference<List<String>>(List.of("", "=IF(A9=\"\",\"\",A9)", "=IF(A9=\"\",\"\",A9)"));
        var options = new CandidateOptions("가상 담당자");
        var headers = new ArrayList<>(Collections.nCopies(33, ""));
        Map.of(0, "후보자ID(전화번호 뒷 8자리)", 3, "담당자", 4, "매칭 진행 상황", 5, "다음 조치",
                11, "자격증 여부", 12, "경력 구분", 13, "현재 소속 여부",
                19, "조건 상세", 25, "정보 전달 동의", 29, "기타 메모").forEach(headers::set);
        Map.of(30, "시작 시기", 31, "활동 시간대", 32, "원하는 지원").forEach(headers::set);
        server.createContext("/v4/spreadsheets/synthetic", exchange -> {
            try (exchange) {
                if (!"Bearer synthetic-auth".equals(exchange.getRequestHeaders().getFirst("Authorization"))) {
                    exchange.sendResponseHeaders(401, -1);
                    return;
                }
                var range = exchange.getRequestURI().getPath();
                Object response;
                if (range.endsWith("/synthetic") && exchange.getRequestMethod().equals("GET")) {
                    var template = new ArrayList<>(Collections.nCopies(33, Map.<String, Object>of()));
                    if (templateReady.get()) {
                        var formula = Map.<String, Object>of("userEnteredValue", Map.of("formulaValue", "=A9"));
                        var validation = Map.<String, Object>of("dataValidation", Map.of("strict", true));
                        template.set(0, Map.of("userEnteredValue", Map.of("stringValue", "12345670")));
                        template.set(1, formula);
                        template.set(2, formula);
                        for (int col : List.of(3, 4, 5, 25)) template.set(col, validation);
                    }
                    var sheet = Map.of("properties", Map.of("sheetId", 0, "title", "2. 고관여후보자 명부",
                            "gridProperties", Map.of("rowCount", gridRows.get(), "columnCount", 44)),
                            "data", List.of(Map.of("rowData", List.of(Map.of("values", template)))));
                    var batch = growth.get();
                    var markedRange = batch == null ? null : batch.path("requests").path(5)
                            .path("addNamedRange").path("namedRange").path("range");
                    // Google returns GridRange without sheetId for the sheet whose ID is zero.
                    var namedRanges = markedRange == null ? List.of() : List.of(Map.of(
                            "name", "HALF_CALL_REGISTRATION_END", "namedRangeId", "marker-id", "range", Map.of(
                                    "startRowIndex", markedRange.path("startRowIndex").asInt(),
                                    "endRowIndex", markedRange.path("endRowIndex").asInt(),
                                    "startColumnIndex", 0, "endColumnIndex", 1)));
                    response = Map.of("sheets", List.of(sheet), "namedRanges", namedRanges);
                } else if (range.endsWith("/synthetic:batchUpdate") && exchange.getRequestMethod().equals("POST")) {
                    growth.set(JSON.readTree(exchange.getRequestBody()));
                    response = Map.of();
                } else if (range.endsWith(TAB + "A10:AG29") && exchange.getRequestMethod().equals("GET")) {
                    var values = expansionFull.get() ? Collections.nCopies(20, List.of("12345679"))
                            : List.of(List.of("12345679"));
                    response = Map.of("range", TAB + "A10:AG29", "values", values);
                } else if (range.endsWith(TAB + "A5:AG5")) {
                    response = Map.of("range", TAB + "A5:AG5", "values", List.of(headers));
                } else if (range.endsWith(TAB + "A6:A")) {
                    var id = prior.get();
                    response = id == null ? Map.of("range", TAB + "A6:A")
                            : Map.of("range", TAB + "A6:A", "values", List.of(List.of(), List.of(id)));
                } else if (range.endsWith(TAB + "A7:AG9") && "GET".equals(exchange.getRequestMethod())
                        && exchange.getRequestURI().getQuery().contains("valueRenderOption=FORMULA")) {
                    response = Map.of("range", TAB + "A7:AG9", "values", List.of(
                            List.of("12345678"), List.of("", "", "", "작성 중인 행"), availableRow.get()));
                } else if ("PUT".equals(exchange.getRequestMethod())
                        && exchange.getRequestURI().getQuery().contains("valueInputOption=RAW")) {
                    var body = JSON.readTree(exchange.getRequestBody());
                    sent.set(body.path("values").path(0));
                    response = Map.of("updatedRows", 1, "updatedRange", range.substring(range.indexOf(TAB)));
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
            assertThatThrownBy(() -> gateway.register(row, "synthetic-auth")).hasMessageContaining("드롭다운");
            assertThat(sent.get()).isNull();
            assertThat(growth.get()).isNull();

            templateReady.set(true);
            var grown = gateway.register(row, "synthetic-auth");
            assertThat(grown.rowNumber()).isEqualTo(10);
            var batch = growth.get();
            var requests = batch.path("requests");
            assertThat(requests.path(0).path("insertDimension").path("range").path("startIndex").asInt()).isEqualTo(9);
            assertThat(requests.path(0).path("insertDimension").path("range").path("endIndex").asInt()).isEqualTo(29);
            assertThat(requests.path(1).path("copyPaste").path("pasteType").stringValue()).isEqualTo("PASTE_FORMAT");
            assertThat(requests.path(2).path("copyPaste").path("pasteType").stringValue())
                    .isEqualTo("PASTE_DATA_VALIDATION");
            for (int index = 3; index <= 4; index++) {
                var copy = requests.path(index).path("copyPaste");
                assertThat(copy.path("pasteType").stringValue()).isEqualTo("PASTE_FORMULA");
                assertThat(copy.path("source").path("startColumnIndex").asInt()).isEqualTo(index - 2);
                assertThat(copy.path("source").path("endColumnIndex").asInt()).isEqualTo(index - 1);
            }
            assertThat(requests.path(5).path("addNamedRange").path("namedRange").path("range").path("endRowIndex").asInt())
                    .isEqualTo(29);
            assertThat(sent.get().path(1).isNull()).isTrue();

            var restarted = new GoogleSheetsGateway(
                    URI.create("http://127.0.0.1:" + server.getAddress().getPort()), "synthetic", 7, 9, options);
            assertThat(restarted.register(row, "synthetic-auth").rowNumber()).isEqualTo(11);
            assertThat(growth.get()).isSameAs(batch);

            expansionFull.set(true);
            assertThat(restarted.register(row, "synthetic-auth").rowNumber()).isEqualTo(30);
            var markerUpdate = growth.get().path("requests").path(5).path("updateNamedRange").path("namedRange");
            assertThat(markerUpdate.path("namedRangeId").stringValue()).isEqualTo("marker-id");
            assertThat(markerUpdate.path("range").path("endRowIndex").asInt()).isEqualTo(49);

            growth.set(null);
            gridRows.set(9);
            assertThat(restarted.register(row, "synthetic-auth").rowNumber()).isEqualTo(10);
            assertThat(growth.get().path("requests").path(0).path("appendDimension").path("length").asInt()).isEqualTo(20);
            sent.set(null);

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
