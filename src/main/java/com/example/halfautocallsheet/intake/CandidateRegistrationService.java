package com.example.halfautocallsheet.intake;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.stereotype.Service;

@Service
final class CandidateRegistrationService {

    private final CandidateOptions options;
    private final CandidateRoster roster;

    CandidateRegistrationService(CandidateOptions options, CandidateRoster roster) {
        this.options = options;
        this.roster = roster;
    }

    CandidateRoster.Result register(CandidateRegistration candidate) {
        var selected = candidate.selections() == null ? Map.<String, String>of() : candidate.selections();
        var invalid = new LinkedHashMap<String, String>();

        var accepted = new HashMap<String, String>();
        for (var field : options.fields()) {
            var choice = selected.get(field.key());
            if (CandidateOptions.OWNER.equals(field.key())) {
                String owner = trim(choice);
                if (owner.isEmpty() || owner.length() > CandidateOptions.OWNER_MAX_LENGTH || owner.lines().count() != 1) {
                    invalid.put(field.key(), "콜 담당자를 한 줄로 1~50자 입력해 주세요.");
                } else {
                    accepted.put(field.key(), owner);
                }
            } else if (field.maxLength() > 0) {
                String text = trim(choice);
                if (text.length() > field.maxLength()) {
                    invalid.put(field.key(), field.label() + "은 " + field.maxLength() + "자까지 입력할 수 있습니다.");
                } else if (!text.isEmpty()) {
                    accepted.put(field.key(), text);
                }
            } else if (choice == null) {
                if (field.required() || selected.containsKey(field.key())) {
                    invalid.put(field.key(), field.label() + " 선택값을 확인해 주세요.");
                }
            } else if (field.choices().contains(choice)) {
                accepted.put(field.key(), choice);
            } else {
                invalid.put(field.key(), field.label() + " 선택지가 올바르지 않습니다.");
            }
        }
        for (var key : selected.keySet()) {
            if (options.fields().stream().noneMatch(field -> field.key().equals(key))) {
                invalid.put("selections", "지원하지 않는 선택 항목이 포함됐습니다.");
            }
        }
        if (!invalid.isEmpty()) {
            throw new InvalidSelections(invalid);
        }

        return roster.register(new CandidateRegistration(candidate.candidateId(), Map.copyOf(accepted),
                trim(candidate.conditions()), trim(candidate.notes())));
    }

    private static String trim(String value) {
        return value == null ? "" : value.strip();
    }

    static final class InvalidSelections extends RuntimeException {
        private final Map<String, String> fields;

        InvalidSelections(Map<String, String> fields) {
            this.fields = Map.copyOf(fields);
        }

        Map<String, String> fields() {
            return fields;
        }
    }
}
