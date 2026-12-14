package com.example.halfautocallsheet.sheets;

import java.net.URI;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.regex.Pattern;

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

    private static final String TAB = "'2. 고관여후보자 명부'!";
    private static final Pattern ROW_RANGE = Pattern.compile("!A([0-9]+)(?::[A-Z]+([0-9]+))?$");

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

            int availableRow = findAvailableRow(auth);
            String range = TAB + "A" + availableRow + ":AG" + availableRow;
            var url = endpoint(range).queryParam("valueInputOption", "RAW").build().encode().toUri();
            var response = http.put().uri(url).headers(auth).contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("range", range, "majorDimension", "ROWS", "values", List.of(mapper.cells(candidate))))
                    .retrieve().onStatus(code -> !code.is2xxSuccessful(),
                            (request, failed) -> { throw responseError(failed.getStatusCode().value()); })
                    .body(JsonNode.class);
            verifyUpdatedRow(response, availableRow);
            return new CandidateRoster.Result(true, availableRow);
        } catch (RestClientException exception) {
            // 응답을 못 받은 쓰기 요청은 성공했을 수도 있어 자동 재전송하지 않는다.
            // 사용자가 다시 등록하면 먼저 A열을 조회한다.
            throw new GoogleProblem(HttpStatus.BAD_GATEWAY,
                    "구글 시트의 응답을 확인하지 못했습니다. 다시 등록하면 중복을 먼저 확인합니다.");
        }
    }

    private int findAvailableRow(Consumer<HttpHeaders> auth) {
        String range = TAB + "A" + firstRegistrationRow + ":AG" + lastRegistrationRow;
        // 표시 값이 빈 문자열인 수식도 보호하려고 수식 자체를 읽는다.
        var rows = read(range, "FORMULA", auth);
        for (int index = 0; index <= lastRegistrationRow - firstRegistrationRow; index++) {
            if (mapper.isAvailable(rows.path(index))) {
                return firstRegistrationRow + index;
            }
        }
        throw new GoogleProblem(HttpStatus.UNPROCESSABLE_CONTENT,
                "등록 범위에 빈 행이 없습니다. 수식과 드롭다운을 준비한 행을 등록 범위에 포함해 주세요.");
    }

    private void verifyHeaders(Consumer<HttpHeaders> auth) {
        mapper.verifyHeaders(read(TAB + "A5:AG5", "FORMATTED_VALUE", auth).path(0));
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
        return UriComponentsBuilder.fromUri(origin).pathSegment("v4", "spreadsheets", spreadsheetId, "values", range);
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

    private static void verifyUpdatedRow(JsonNode response, int expectedRow) {
        String range = response == null ? null : response.path("updatedRange").stringValue(null);
        if (range != null && response.path("updatedRows").asInt(0) == 1) {
            var row = ROW_RANGE.matcher(range);
            String expected = Integer.toString(expectedRow);
            if (row.find() && expected.equals(row.group(1))
                    && (row.group(2) == null || expected.equals(row.group(2)))) {
                return;
            }
        }
        throw new GoogleProblem(HttpStatus.BAD_GATEWAY,
                "등록 행을 확인하지 못했습니다. 다시 등록하면 중복을 먼저 확인합니다.");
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
