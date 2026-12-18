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
        var initialRow = new ArrayList<>(Collections.nCopies(51, ""));
        initialRow.set(1, "=IF(A9=\"\",\"\",A9)");
        initialRow.set(2, "=IF(A9=\"\",\"\",A9)");
        initialRow.set(13, "=IF(A9=\"\",\"\",A9)");
        var availableRow = new AtomicReference<List<String>>(initialRow);
        var options = new CandidateOptions("가상 담당자");
        var headers = new ArrayList<>(List.of("후보자 ID", "이름", "연락처", "담당자", "매칭 진행 상황", "다음 조치",
                    "상담날짜", "본업 여부", "거주지", "현직 설계사 여부", "보험 경력", "자격증",
                    "활동 형태", "활동 시작 시점", "활동 가능 시간", "희망 월수입", "희망 조건", "고려 사항",
                    "연락 가능 시간", "미팅 가능 시간", "이동 가능 지역", "정보 전달 동의",
                    "이동 가능 지역(이전)", "조건 상세", "면담 희망 일정", "연락 편한 시간", "이동·중단 이유(이전)",
                    "다음 연락 예정일", "신청일", "현재 직업", "활동 가능 요일·시간", "시작 희망 시점",
                    "최우선 조건", "기피 조건", "담당자에게 할 질문", "대면 면담 가능 여부", "전달 제외 내용",
                    "케어 가입 여부", "상담 완료일", "기타 메모", "소재명", "광고세트명", "캠페인명", "양식명",
                    "주 시작일(자동)", "매칭 시도 수(자동)", "처리 구분(자동)", "경과일(자동)", "기한 초과(자동)",
                    "매칭 미시도(자동)", "케어 매칭(자동)"));
        server.createContext("/v4/spreadsheets/synthetic", exchange -> {
            try (exchange) {
                if (!"Bearer synthetic-auth".equals(exchange.getRequestHeaders().getFirst("Authorization"))) {
                    exchange.sendResponseHeaders(401, -1);
                    return;
                }
                var range = exchange.getRequestURI().getPath();
                Object response;
                if (range.endsWith("/synthetic") && exchange.getRequestMethod().equals("GET")
                        && !exchange.getRequestURI().getQuery().contains("namedRanges")) {
                    response = Map.of("sheets", List.of(Map.of("properties", Map.of("sheetId", 0, "title", "2. 고관여후보자 명부"))));
                } else if (range.endsWith("/synthetic") && exchange.getRequestMethod().equals("GET")) {
                    var template = new ArrayList<>(Collections.nCopies(51, Map.<String, Object>of()));
                    if (templateReady.get()) {
                        var formula = Map.<String, Object>of("userEnteredValue", Map.of("formulaValue", "=A9"));
                        var validation = Map.<String, Object>of("dataValidation", Map.of("strict", true));
                        template.set(0, Map.of("userEnteredValue", Map.of("stringValue", "12345670")));
                        template.set(1, formula);
                        template.set(2, formula);
                                                for (int col : List.of(3, 4, 5, 13, 21)) template.set(col, validation);
                        template.set(13, Map.of("userEnteredValue", formula.get("userEnteredValue"),
                                "dataValidation", validation.get("dataValidation")));
                        template.set(40, formula);
                    }
                    var sheet = Map.of("properties", Map.of("sheetId", 0, "title", "2. 고관여후보자 명부",
                            "gridProperties", Map.of("rowCount", gridRows.get(), "columnCount", 51)),
                            "data", List.of(Map.of("rowData", List.of(Map.of("values", template)))));
                    var batch = growth.get();
                    var markedRange = batch == null ? null : batch.path("requests").path(7)
                            .path("addNamedRange").path("namedRange").path("range");
                    // Google returns GridRange without sheetId for the sheet whose ID is zero.
                    var namedRanges = markedRange == null ? List.of() : List.of(Map.of(
                            "name", "HALF_CALL_REGISTRATION_END", "namedRangeId", "marker-id", "range", Map.of(
                                    "startRowIndex", markedRange.path("startRowIndex").asInt(),
                                    "endRowIndex", markedRange.path("endRowIndex").asInt(),
                                    "startColumnIndex", 0, "endColumnIndex", 1)));
                    response = Map.of("sheets", List.of(sheet), "namedRanges", namedRanges);
                } else if (range.endsWith("/synthetic:batchUpdate") && exchange.getRequestMethod().equals("POST")) {
                    var batch = JSON.readTree(exchange.getRequestBody());
                    var requests = batch.path("requests");
                    if (requests.path(0).has("updateCells")) {
                        var row = JSON.createArrayNode();
                        for (int i = 0; i < 51; i++) row.addNull();
                        for (var request : requests) {
                            var update = request.path("updateCells");
                            assertThat(update.path("fields").stringValue()).isEqualTo("userEnteredValue");
                            row.set(update.path("start").path("columnIndex").asInt(),
                                    update.path("rows").path(0).path("values").path(0).path("userEnteredValue").path("stringValue"));
                        }
                        sent.set(row);
                        response = Map.of("replies", Collections.nCopies(requests.size(), Map.of()));
                    } else {
                        growth.set(batch);
                        response = Map.of();
                    }
                } else if (range.endsWith(TAB + "A10:AY29") && exchange.getRequestMethod().equals("GET")) {
                    var values = expansionFull.get() ? Collections.nCopies(20, List.of("12345679"))
                            : List.of(List.of("12345679"));
                    response = Map.of("range", TAB + "A10:AY29", "values", values);
                } else if (range.endsWith(TAB + "A5:AY5")) {
                    response = Map.of("range", TAB + "A5:AY5", "values", List.of(headers));
                } else if (range.endsWith(TAB + "A6:A")) {
                    var id = prior.get();
                    response = id == null ? Map.of("range", TAB + "A6:A")
                            : Map.of("range", TAB + "A6:A", "values", List.of(List.of(), List.of(id)));
                } else if (range.endsWith(TAB + "A7:AY9") && "GET".equals(exchange.getRequestMethod())
                        && exchange.getRequestURI().getQuery().contains("valueRenderOption=FORMULA")) {
                    response = Map.of("range", TAB + "A7:AY9", "values", List.of(
                            List.of("12345678"), List.of("", "", "", "작성 중인 행"), availableRow.get()));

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
                    Map.ofEntries(Map.entry("owner", "가상 담당자"), Map.entry("license", "미보유"),
                            Map.entry("hours", "평일 저녁"), Map.entry("consent", "N"), Map.entry("start", "바로"),
                            Map.entry("employment", "본업 있음"), Map.entry("currentAgent", "아니오"),
                            Map.entry("experience", "무경력"), Map.entry("earnings", "100-200만원"),
                            Map.entry("considerations", "고려사항"), Map.entry("area", "인천"),
                            Map.entry("meeting", "평일 저녁"), Map.entry("phone", "평일 낮")),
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
            assertThat(cells.path(7).stringValue()).isEqualTo("본업 있음");
            assertThat(cells.path(9).stringValue()).isEqualTo("아니오");
            assertThat(cells.path(10).stringValue()).isEqualTo("무경력");
            assertThat(cells.path(13).stringValue()).isEqualTo("바로");
            assertThat(cells.path(14).stringValue()).isEqualTo("평일 저녁");
            assertThat(cells.path(15).stringValue()).isEqualTo("100-200만원");
            assertThat(cells.path(16).stringValue()).isEqualTo("재택 선호");
            assertThat(cells.path(17).stringValue()).isEqualTo("고려사항");
            assertThat(cells.path(18).stringValue()).isEqualTo("평일 낮");
            assertThat(cells.path(19).stringValue()).isEqualTo("평일 저녁");
            assertThat(cells.path(20).stringValue()).isEqualTo("인천");
            assertThat(cells.path(21).stringValue()).isEqualTo("N");
            assertThat(cells.path(39).stringValue()).isEqualTo("가상 메모");
            for (int index = 0; index < cells.size(); index++) {
                if (!List.of(0, 3, 4, 5, 7, 9, 10, 11, 13, 14, 15, 16, 17, 18, 19, 20, 21, 39).contains(index)) {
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
            var formulaColumns = List.of(1, 2, 13, 40);
            for (int index = 3; index <= 6; index++) {
                var copy = requests.path(index).path("copyPaste");
                assertThat(copy.path("pasteType").stringValue()).isEqualTo("PASTE_FORMULA");
                assertThat(copy.path("source").path("startColumnIndex").asInt()).isEqualTo(formulaColumns.get(index - 3));
                assertThat(copy.path("source").path("endColumnIndex").asInt()).isEqualTo(formulaColumns.get(index - 3) + 1);
            }
            assertThat(requests.path(7).path("addNamedRange").path("namedRange").path("range").path("endRowIndex").asInt())
                    .isEqualTo(29);
            assertThat(sent.get().path(1).isNull()).isTrue();

            var restarted = new GoogleSheetsGateway(
                    URI.create("http://127.0.0.1:" + server.getAddress().getPort()), "synthetic", 7, 9, options);
            assertThat(restarted.register(row, "synthetic-auth").rowNumber()).isEqualTo(11);
            assertThat(growth.get()).isSameAs(batch);

            expansionFull.set(true);
            assertThat(restarted.register(row, "synthetic-auth").rowNumber()).isEqualTo(30);
            var markerUpdate = growth.get().path("requests").path(7).path("updateNamedRange").path("namedRange");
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

            headers.set(21, "잘못된 열");
            assertThatThrownBy(() -> gateway.register(row, "synthetic-auth")).hasMessageContaining("정보 전달 동의");
            assertThat(sent.get()).isNull();
        } finally {
            server.stop(0);
        }
    }
}
