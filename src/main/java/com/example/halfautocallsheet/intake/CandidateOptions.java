package com.example.halfautocallsheet.intake;

import java.util.Arrays;
import java.util.List;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public final class CandidateOptions {

    static final String OWNER = "owner";
    static final int OWNER_MAX_LENGTH = 50;

    private final List<Field> fields;

    public CandidateOptions(@Value("${intake.owners:}") String configuredOwners) {
        var owners = Arrays.stream(configuredOwners.split(","))
                .map(String::strip).filter(value -> !value.isEmpty()).distinct().toList();
        fields = List.of(
                choice(OWNER, "담당자", 3, true, owners),
                choice("employment", "본업 여부", 7, false, List.of("본업 있음", "본업 없음", "미확인")),
                choice("earnings", "희망 월수입", 15, false, List.of(
                        "50만원 미만", "50-100만원", "100-200만원", "200-300만원", "300만원 이상",
                        "200만원 미만", "200-400만원", "400-700만원", "700-1000만원", "1000만원 이상", "미정", "미확인")),
                text("hours", "활동 가능 시간", 14, 40),
                choice("start", "활동 시작 시점", 13, false, List.of("바로", "1개월 안", "3개월 안", "미정")),
                choice("experience", "보험 경력", 10, false, List.of("무경력", "1년 미만", "1~3년", "3년 이상")),
                text("license", "자격증", 11, 40),
                choice("currentAgent", "현직 설계사 여부", 9, false, List.of("예", "아니오", "미확인", "해촉 예정")),
                text("considerations", "고려 사항", 17, 100),
                text("area", "이동 가능 지역", 20, 40),
                text("meeting", "미팅 가능 시간", 19, 40),
                text("phone", "연락 가능 시간", 18, 40),
                choice("consent", "정보 전달 동의", 21, true, List.of("Y", "N"))
        );
    }

    public List<Field> fields() {
        return fields;
    }

    private static Field choice(String key, String label, int column, boolean required, List<String> choices) {
        return new Field(key, label, column, required, choices, 0);
    }

    private static Field text(String key, String label, int column, int maxLength) {
        return new Field(key, label, column, false, List.of(), maxLength);
    }

    public record Field(String key, String label, int column, boolean required, List<String> choices, int maxLength) {
    }
}
