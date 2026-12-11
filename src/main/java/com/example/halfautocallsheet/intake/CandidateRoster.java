package com.example.halfautocallsheet.intake;

public interface CandidateRoster {

    String mode();

    Result register(CandidateRegistration candidate);

    record Result(boolean created, int rowNumber) {
    }
}
