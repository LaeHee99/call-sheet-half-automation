package com.example.halfautocallsheet.intake;

import java.util.HashMap;
import java.util.Map;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "intake.mode", havingValue = "demo", matchIfMissing = true)
final class DemoCandidateRoster implements CandidateRoster {

    private final Map<String, Integer> rows = new HashMap<>();

    @Override
    public String mode() {
        return "demo";
    }

    @Override
    public synchronized Result register(CandidateRegistration candidate) {
        var existing = rows.get(candidate.candidateId());
        if (existing != null) {
            return new Result(false, existing);
        }
        int row = rows.size() + 6; // 명부의 머리글은 5행이다.
        rows.put(candidate.candidateId(), row);
        return new Result(true, row);
    }
}
