package com.example.halfautocallsheet.sheets;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import com.example.halfautocallsheet.intake.CandidateOptions;
import com.example.halfautocallsheet.intake.CandidateRegistration;
import com.example.halfautocallsheet.intake.CandidateRoster;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.util.UriComponentsBuilder;

import tools.jackson.databind.JsonNode;

@Component
@ConditionalOnProperty(name = "intake.mode", havingValue = "google")
final class GoogleSheetsGateway {

    private static final String SHEET_TITLE = "2. 고관여후보자 명부";
    private static final String TAB = "'" + SHEET_TITLE + "'!";
    private static final String CAPACITY_RANGE = "HALF_CALL_REGISTRATION_END";
    private static final int GROWTH_ROWS = 20;
    private static final int ROSTER_COLUMNS = CandidateSheetRowMapper.WIDTH; // A ~ AY


    private final RestClient http = GoogleHttp.create();
    private final URI origin;
    private final String spreadsheetId;
    private final CandidateSheetRowMapper mapper;
    private final int firstRegistrationRow;
    private final int lastRegistrationRow;

    @Autowired
    GoogleSheetsGateway(@Value("${intake.google.spreadsheet-id:}") String spreadsheetId,
                        @Value("${intake.google.first-registration-row:6}") int firstRegistrationRow,
                        @Value("${intake.google.last-registration-row:0}") int lastRegistrationRow,
                        CandidateOptions options) {
        this(URI.create("https://sheets.googleapis.com"), spreadsheetId.strip(),
                firstRegistrationRow, lastRegistrationRow, options);
    }

    GoogleSheetsGateway(URI origin, String spreadsheetId, int firstRegistrationRow, int lastRegistrationRow,
                        CandidateOptions options) {
        this.origin = origin;
        this.spreadsheetId = spreadsheetId;
        this.firstRegistrationRow = firstRegistrationRow;
        this.lastRegistrationRow = lastRegistrationRow;
        this.mapper = new CandidateSheetRowMapper(options);
    }

    boolean configured() {
        return spreadsheetId.matches("[a-zA-Z0-9_-]+");
    }

    void verifyConnection(String accessToken) {
        try {
            verifyHeaders(headers -> headers.setBearerAuth(accessToken));
        } catch (RestClientException exception) {
            throw new GoogleProblem(HttpStatus.BAD_GATEWAY, "구글 시트의 머리글을 읽지 못했습니다.");
        }
    }

    synchronized CandidateRoster.Result register(CandidateRegistration candidate, String accessToken) {
        Consumer<HttpHeaders> auth = headers -> headers.setBearerAuth(accessToken);
        try {
            verifyHeaders(auth);
            int row = findRow(read(TAB + "A6:A", "UNFORMATTED_VALUE", auth), candidate.candidateId());
            if (row >= 6) {
                return new CandidateRoster.Result(false, row);
            }
            if (firstRegistrationRow < 6 || lastRegistrationRow < firstRegistrationRow) {
                throw new GoogleProblem(HttpStatus.SERVICE_UNAVAILABLE,
                        "구글 시트의 기존 등록 행 범위를 설정해 주세요.");
            }

            int availableRow = findAvailableRow(firstRegistrationRow, lastRegistrationRow, auth);
            if (availableRow < 0) {
                availableRow = findOrPrepareMoreRows(auth);
            }
            writeCandidate(availableRow, candidate, auth);
            return new CandidateRoster.Result(true, availableRow);
        } catch (RestClientException exception) {
            // 응답을 못 받은 쓰기 요청은 성공했을 수도 있어 자동 재전송하지 않는다.
            // 사용자가 다시 등록하면 먼저 A열을 조회한다.
            throw new GoogleProblem(HttpStatus.BAD_GATEWAY,
                    "구글 시트의 응답을 확인하지 못했습니다. 다시 등록하면 중복을 먼저 확인합니다.");
        }
    }

    private void writeCandidate(int row, CandidateRegistration candidate, Consumer<HttpHeaders> auth) {
        var url = spreadsheetEndpoint(spreadsheetId)
                .queryParam("fields", "sheets(properties(sheetId,title))")
                .queryParam("ranges", TAB + "A5")
                .build().encode().toUri();
        var document = http.get().uri(url).headers(auth).retrieve()
                .onStatus(code -> !code.is2xxSuccessful(),
                        (request, failed) -> { throw responseError(failed.getStatusCode().value()); })
                .body(JsonNode.class);
        var sheet = document == null ? null : document.path("sheets").valueStream()
                .filter(item -> SHEET_TITLE.equals(item.path("properties").path("title").stringValue(null)))
                .findFirst().orElse(null);
        if (sheet == null || !sheet.path("properties").path("sheetId").isIntegralNumber()) {
            throw new GoogleProblem(HttpStatus.BAD_GATEWAY, "등록 탭의 정보를 확인하지 못했습니다.");
        }

        int sheetId = sheet.path("properties").path("sheetId").asInt();
        var cells = mapper.cells(candidate);
        var requests = new ArrayList<Map<String, Object>>();
        for (int column = 0; column < cells.size(); column++) {
            String value = cells.get(column);
            if (value == null) continue;
            // 값만 갱신한다. 기존 숫자·텍스트 서식과 드롭다운을 함께 보존한다.
            requests.add(Map.of("updateCells", Map.of(
                    "start", Map.of("sheetId", sheetId, "rowIndex", row - 1, "columnIndex", column),
                    "rows", List.of(Map.of("values", List.of(Map.of("userEnteredValue", Map.of("stringValue", value))))),
                    "fields", "userEnteredValue")));
        }
        var response = http.post()
                .uri(spreadsheetEndpoint(spreadsheetId + ":batchUpdate").build().encode().toUri()).headers(auth)
                .contentType(MediaType.APPLICATION_JSON).body(Map.of("requests", requests))
                .retrieve().onStatus(code -> !code.is2xxSuccessful(),
                        (request, failed) -> { throw responseError(failed.getStatusCode().value()); })
                .body(JsonNode.class);
        if (response == null || response.path("replies").size() != requests.size()) {
            throw new GoogleProblem(HttpStatus.BAD_GATEWAY,
                    "등록 행을 확인하지 못했습니다. 다시 등록하면 중복을 먼저 확인합니다.");
        }
    }

    private int findAvailableRow(int firstRow, int lastRow, Consumer<HttpHeaders> auth) {
        String range = TAB + "A" + firstRow + ":AY" + lastRow;
        // 표시 값이 빈 문자열인 수식도 보호하려고 수식 자체를 읽는다.
        var rows = read(range, "FORMULA", auth);
        for (int index = 0; index <= lastRow - firstRow; index++) {
            if (mapper.isAvailable(rows.path(index))) {
                return firstRow + index;
            }
        }
        return -1;
    }

    private int findOrPrepareMoreRows(Consumer<HttpHeaders> auth) {
        var url = spreadsheetEndpoint(spreadsheetId)
                .queryParam("fields", "sheets(properties(sheetId,title,gridProperties(rowCount,columnCount)),"
                        + "data(rowData(values(userEnteredValue,dataValidation)))),namedRanges(namedRangeId,name,range)")
                .queryParam("ranges", TAB + lastRegistrationRow + ":" + lastRegistrationRow)
                .build().encode().toUri();
        var document = http.get().uri(url).headers(auth).retrieve()
                .onStatus(code -> !code.is2xxSuccessful(),
                        (request, failed) -> { throw responseError(failed.getStatusCode().value()); })
                .body(JsonNode.class);

        var sheet = document == null ? null : document.path("sheets").valueStream()
                .filter(item -> SHEET_TITLE.equals(item.path("properties").path("title").stringValue(null)))
                .findFirst().orElse(null);
        var props = sheet == null ? null : sheet.path("properties");
        if (props == null || !props.path("sheetId").isIntegralNumber()) {
            throw new GoogleProblem(HttpStatus.BAD_GATEWAY, "등록 탭의 행 정보를 확인하지 못했습니다.");
        }
        int sheetId = props.path("sheetId").asInt();
        int gridRows = props.path("gridProperties").path("rowCount").asInt();
        int columns = Math.min(ROSTER_COLUMNS, props.path("gridProperties").path("columnCount").asInt());

        var marker = document.path("namedRanges").valueStream()
                .filter(named -> CAPACITY_RANGE.equals(named.path("name").stringValue(null)))
                .findFirst().orElse(null);
        int boundary = lastRegistrationRow;
        if (marker != null) {
            var markedRange = marker.path("range");
            int markedEnd = markedRange.path("endRowIndex").asInt();
            // Google omits sheetId in a named GridRange when it is zero.
            if (markedEnd < firstRegistrationRow || markedEnd > gridRows
                    || markedRange.path("sheetId").asInt(0) != sheetId
                    || markedRange.path("startRowIndex").asInt(-1) != markedEnd - 1
                    || !marker.path("namedRangeId").isString()) {
                throw new GoogleProblem(HttpStatus.BAD_GATEWAY, "자동으로 보충한 명부 행의 범위를 확인하지 못했습니다.");
            }
            if (markedEnd > boundary) {
                int availableRow = findAvailableRow(boundary + 1, markedEnd, auth);
                if (availableRow >= 0) return availableRow;
                boundary = markedEnd;
            }
        }

        var templateCells = sheet.path("data").path(0).path("rowData").path(0).path("values");
        if (columns < CandidateSheetRowMapper.WIDTH || gridRows < boundary
                || !templateCells.path(1).path("userEnteredValue").path("formulaValue").isString()
                || !templateCells.path(2).path("userEnteredValue").path("formulaValue").isString()
                || List.of(3, 4, 5, 13, 21).stream().anyMatch(col -> !templateCells.path(col).path("dataValidation").isObject())) {
            throw new GoogleProblem(HttpStatus.UNPROCESSABLE_CONTENT,
                    "등록 범위 마지막 행의 B·C 수식과 D·E·F·N·V 드롭다운을 확인해 주세요.");
        }

        int count = boundary == gridRows ? GROWTH_ROWS : Math.min(GROWTH_ROWS, gridRows - boundary);
        int newEnd = boundary + count;
        var requests = new ArrayList<Map<String, Object>>();
        if (boundary == gridRows) {
            requests.add(Map.of("appendDimension", Map.of("sheetId", sheetId, "dimension", "ROWS", "length", count)));
        } else {
            requests.add(Map.of("insertDimension", Map.of("range", Map.of("sheetId", sheetId, "dimension", "ROWS",
                    "startIndex", boundary, "endIndex", newEnd), "inheritFromBefore", true)));
        }
        var source = gridRange(sheetId, lastRegistrationRow - 1, lastRegistrationRow, 0, columns);
        var destination = gridRange(sheetId, boundary, newEnd, 0, columns);
        requests.add(copyPaste(source, destination, "PASTE_FORMAT"));
        requests.add(copyPaste(source, destination, "PASTE_DATA_VALIDATION"));
        // 수식이 있는 자동 채움 칸만 복제한다. 후보자 값이나 직접 입력 칸은 복제하지 않는다.
        for (int column = 0; column < columns; column++) {
            if (mapper.isTemplateFormulaColumn(column)
                    && templateCells.path(column).path("userEnteredValue").path("formulaValue").isString()) {
                requests.add(copyPaste(gridRange(sheetId, lastRegistrationRow - 1, lastRegistrationRow, column, column + 1),
                        gridRange(sheetId, boundary, newEnd, column, column + 1), "PASTE_FORMULA"));
            }
        }
        // 범위 표시도 같은 요청에 저장한다. 앱을 재시작해도 보충한 행부터 다시 사용할 수 있다.
        var markerRange = gridRange(sheetId, newEnd - 1, newEnd, 0, 1);
        if (marker == null) {
            requests.add(Map.of("addNamedRange", Map.of("namedRange", Map.of("name", CAPACITY_RANGE, "range", markerRange))));
        } else {
            requests.add(Map.of("updateNamedRange", Map.of("namedRange", Map.of(
                    "namedRangeId", marker.path("namedRangeId").stringValue(), "range", markerRange), "fields", "range")));
        }

        http.post().uri(spreadsheetEndpoint(spreadsheetId + ":batchUpdate").build().encode().toUri()).headers(auth)
                .contentType(MediaType.APPLICATION_JSON).body(Map.of("requests", requests))
                .retrieve().onStatus(code -> !code.is2xxSuccessful(),
                        (request, failed) -> { throw responseError(failed.getStatusCode().value()); })
                .toBodilessEntity();
        return boundary + 1;
    }

    private static Map<String, Object> copyPaste(Map<String, Integer> source, Map<String, Integer> destination,
                                                  String pasteType) {
        return Map.of("copyPaste", Map.of("source", source, "destination", destination,
                "pasteType", pasteType, "pasteOrientation", "NORMAL"));
    }

    private static Map<String, Integer> gridRange(int sheetId, int startRowIndex, int endRowIndex,
                                                   int startColumnIndex, int endColumnIndex) {
        return Map.of("sheetId", sheetId, "startRowIndex", startRowIndex, "endRowIndex", endRowIndex,
                "startColumnIndex", startColumnIndex, "endColumnIndex", endColumnIndex);
    }

    private void verifyHeaders(Consumer<HttpHeaders> auth) {
        mapper.verifyHeaders(read(TAB + "A5:AY5", "FORMATTED_VALUE", auth).path(0));
    }

    private JsonNode read(String range, String render, Consumer<HttpHeaders> auth) {
        var url = endpoint(range).queryParam("valueRenderOption", render).build().encode().toUri();
        var response = http.get().uri(url).headers(auth).retrieve()
                .onStatus(code -> !code.is2xxSuccessful(),
                        (request, failed) -> { throw responseError(failed.getStatusCode().value()); })
                .body(JsonNode.class);
        if (response == null || !response.path("range").isString()
                || (response.has("values") && !response.path("values").isArray())) {
            throw new GoogleProblem(HttpStatus.BAD_GATEWAY, "구글 시트가 올바른 범위 데이터를 반환하지 않았습니다.");
        }
        return response.path("values");
    }

    private UriComponentsBuilder endpoint(String range) {
        return spreadsheetEndpoint(spreadsheetId).pathSegment("values", range);
    }

    private UriComponentsBuilder spreadsheetEndpoint(String documentPath) {
        return UriComponentsBuilder.fromUri(origin).pathSegment("v4", "spreadsheets", documentPath);
    }

    private static int findRow(JsonNode ids, String candidateId) {
        int row = 6;
        for (var values : ids) {
            var cell = values.path(0);
            if (cell.isString() && candidateId.equals(cell.stringValue().strip())) {
                return row;
            }
            if (cell.isNumber()) {
                // 이미 숫자로 저장된 ID는 앞쪽 0이 없을 수 있다.
                var numeric = cell.toString();
                if (numeric.matches("[0-9]{1,8}") && candidateId.equals("0".repeat(8 - numeric.length()) + numeric)) {
                    return row;
                }
            }
            row++;
        }
        return -1;
    }

    private static GoogleProblem responseError(int status) {
        return switch (status) {
            case 401 -> new GoogleProblem(HttpStatus.UNAUTHORIZED, "구글 계정을 다시 연결해 주세요.");
            case 403 -> new GoogleProblem(HttpStatus.FORBIDDEN, "대상 명부에 대한 구글 계정 권한을 확인해 주세요.");
            case 404 -> new GoogleProblem(HttpStatus.BAD_GATEWAY, "대상 시트 ID와 접근 권한을 확인해 주세요.");
            default -> new GoogleProblem(HttpStatus.BAD_GATEWAY, "구글 시트를 처리하지 못했습니다. 잠시 후 다시 시도해 주세요.");
        };
    }
}
