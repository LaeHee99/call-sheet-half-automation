package com.example.halfautocallsheet.sheets;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.example.halfautocallsheet.intake.CandidateOptions;
import com.example.halfautocallsheet.intake.CandidateRegistration;

import org.springframework.http.HttpStatus;

import tools.jackson.databind.JsonNode;

final class CandidateSheetRowMapper {

    static final int WIDTH = 51; // A ~ AY
    private static final int START_COLUMN = 13; // N: 템플릿 수식이 있어도 상담에서 선택한 값으로 갱신 가능
    private static final Set<Integer> AUTO_FILLED_COLUMNS = Set.of(1, 2, 6, 8, 12, 28, 31); // B, C, G, I, M, AC, AF
    private final Map<Integer, String> headers = new LinkedHashMap<>();
    private final List<CandidateOptions.Field> fields;

    CandidateSheetRowMapper(CandidateOptions options) {
        this.fields = options.fields();
        headers.put(0, "후보자ID");
        headers.put(4, "매칭 진행 상황");
        headers.put(5, "다음 조치");
        headers.put(16, "희망 조건");
        headers.put(39, "기타 메모");
        headers.put(1, "이름");
        headers.put(2, "연락처");
        headers.put(6, "상담날짜");
        headers.put(8, "거주지");
        headers.put(12, "활동 형태");
        headers.put(28, "신청일");
        headers.put(31, "시작 희망 시점");
        headers.put(40, "소재명");
        headers.put(50, "케어 매칭(자동)");
        fields.forEach(field -> headers.put(field.column(), field.label()));
    }

    void verifyHeaders(JsonNode actual) {
        for (var expected : headers.entrySet()) {
            var label = expected.getValue().replaceAll("\\s+", "");
            var cell = actual.path(expected.getKey()).stringValue(null);
            var title = cell == null ? "" : cell.replaceAll("\\s+", "");
            if (!title.equals(label) && !(expected.getKey() == 0
                    && title.startsWith(label + "(") && title.endsWith(")"))) {
                throw new GoogleProblem(HttpStatus.BAD_GATEWAY,
                        "명부 5행의 머리글을 확인해 주세요. 예상한 열: " + expected.getValue());
            }
        }
    }

    boolean isAutoFilledColumn(int column) {
        return column >= 40 || AUTO_FILLED_COLUMNS.contains(column); // AO ~ AY도 자동 채움
    }

    boolean isTemplateFormulaColumn(int column) {
        return column == START_COLUMN || isAutoFilledColumn(column);
    }

    boolean isAvailable(JsonNode row) {
        // 자동 채움 수식은 그대로 둔다. 나머지 열에 값이 있으면 작성 중인 행으로 본다.
        for (int column = 0; column < WIDTH; column++) {
            var cell = row.path(column);
            boolean empty = cell.isMissingNode() || cell.isNull()
                    || (cell.isString() && cell.stringValue().isEmpty());
            boolean startFormula = column == START_COLUMN && cell.isString() && cell.stringValue().startsWith("=");
            if (!isAutoFilledColumn(column) && !empty && !startFormula) {
                return false;
            }
        }
        return true;
    }

    List<String> cells(CandidateRegistration candidate) {
        // Sheets API는 null 셀을 건너뛴다. 시트가 채우는 B·C 등의 값에 손대지 않는다.
        var row = new ArrayList<String>(Collections.nCopies(WIDTH, null));
        row.set(0, candidate.candidateId());
        row.set(4, "매칭 대기");
        row.set(5, "GA 탐색");
        row.set(16, blankToNull(candidate.conditions()));
        row.set(39, blankToNull(candidate.notes()));
        for (var field : fields) {
            row.set(field.column(), candidate.selections().get(field.key()));
        }
        return row;
    }

    private static String blankToNull(String value) {
        return value.isEmpty() ? null : value;
    }
}
