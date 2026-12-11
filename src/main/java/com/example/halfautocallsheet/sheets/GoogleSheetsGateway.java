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

    @Autowired
    GoogleSheetsGateway(@Value("${intake.google.spreadsheet-id:}") String spreadsheetId, CandidateOptions options) {
        this(URI.create("https://sheets.googleapis.com"), spreadsheetId.strip(), options);
    }

    GoogleSheetsGateway(URI origin, String spreadsheetId, CandidateOptions options) {
        this.origin = origin;
        this.spreadsheetId = spreadsheetId;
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
            // A열을 기준으로 마지막 등록 행을 찾고, 실제로 보낼 값은 한 행에 모아서 추가한다.
            var url = endpoint(TAB + "A5:A:append").queryParam("valueInputOption", "RAW")
                    .queryParam("insertDataOption", "INSERT_ROWS").build().encode().toUri();
            var response = http.post().uri(url).headers(auth).contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("majorDimension", "ROWS", "values", List.of(mapper.cells(candidate))))
                    .retrieve().onStatus(code -> !code.is2xxSuccessful(),
                            (request, failed) -> { throw responseError(failed.getStatusCode().value()); })
                    .body(JsonNode.class);
            return new CandidateRoster.Result(true, updatedRow(response));
        } catch (RestClientException exception) {
            // 응답을 못 받은 추가 요청은 성공했을 수도 있어 자동 재전송하지 않는다.
            // 사용자가 다시 등록하면 먼저 A열을 조회한다.
            throw new GoogleProblem(HttpStatus.BAD_GATEWAY,
                    "구글 시트의 응답을 확인하지 못했습니다. 다시 등록하면 중복을 먼저 확인합니다.");
        }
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

    private static int updatedRow(JsonNode response) {
        var updates = response == null ? null : response.path("updates");
        String range = updates == null ? null : updates.path("updatedRange").stringValue(null);
        if (range != null && updates.path("updatedRows").asInt(0) == 1) {
            var row = ROW_RANGE.matcher(range);
            if (row.find() && (row.group(2) == null || row.group(1).equals(row.group(2)))) {
                try {
                    int rowNumber = Integer.parseInt(row.group(1));
                    if (rowNumber >= 6) return rowNumber;
                } catch (NumberFormatException ignored) {
                    // 잘못된 범위 응답도 성공으로 표시하지 않는다.
                }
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
