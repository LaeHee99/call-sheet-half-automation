package com.example.halfautocallsheet.intake;

import java.util.Map;

public record CandidateRegistration(String candidateId, Map<String, String> selections,
                                    String conditions, String notes) {
}
