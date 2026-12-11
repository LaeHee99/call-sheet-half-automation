package com.example.halfautocallsheet.intake;

import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public final class CandidateOptions {

    static final String OWNER = "owner";
    static final String OWNER_SETUP_MESSAGE = "로컬 설정의 담당자 목록(intake.owners)을 설정해 주세요.";

    private final List<Field> fields;

    public CandidateOptions(@Value("${intake.owners:}") String configuredOwners) {
        var owners = Arrays.stream(configuredOwners.split(","))
                .map(String::strip).filter(value -> !value.isEmpty()).distinct().toList();
        fields = Stream.concat(
                owners.isEmpty() ? Stream.empty() : Stream.of(field(OWNER, "담당자", 3, true, owners)),
                Stream.of(
                        field("license", "자격증 여부", 11, false, List.of("보유", "미보유", "취득 예정", "미확인")),
                        field("experience", "경력 구분", 12, false, List.of("무경력", "1년 미만", "1~3년", "3년 이상")),
                        field("affiliation", "현재 소속 여부", 13, false, List.of("미소속", "소속 중", "해촉 예정", "미확인")),
                        field("start", "시작 시기", 30, false, List.of("바로", "1개월 안", "3개월 안", "미정")),
                        field("hours", "활동 시간대", 31, false, List.of("평일 낮", "평일 저녁", "주말", "시간 무관", "협의")),
                        field("support", "원하는 지원", 32, false, List.of("교육", "DB·영업 지원", "수수료", "유연 근무", "기타")),
                        field("consent", "정보 전달 동의", 25, true, List.of("Y", "N"))
                )).toList();
    }

    boolean hasOwners() {
        return fields.stream().anyMatch(field -> field.key().equals(OWNER));
    }

    public List<Field> fields() {
        return fields;
    }

    private static Field field(String key, String label, int column, boolean required, List<String> choices) {
        return new Field(key, label, column, required, choices);
    }

    public record Field(String key, String label, int column, boolean required, List<String> choices) {
    }
}
