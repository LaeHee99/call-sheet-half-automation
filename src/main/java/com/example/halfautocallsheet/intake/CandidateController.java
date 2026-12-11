package com.example.halfautocallsheet.intake;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/candidates")
final class CandidateController {

    private final CandidateOptions options;
    private final CandidateRegistrationService service;
    private final CandidateRoster roster;
    private final boolean desktop;
    // 앱을 다시 시작하면 이전 실행에서 브라우저가 기억한 담당자를 복원하지 않는다.
    private final UUID runId = UUID.randomUUID();

    CandidateController(CandidateOptions options, CandidateRegistrationService service, CandidateRoster roster,
                        @Value("${intake.desktop.enabled:false}") boolean desktop) {
        this.options = options;
        this.service = service;
        this.roster = roster;
        this.desktop = desktop;
    }

    @GetMapping("/options")
    FormOptions options() {
        var fields = options.fields().stream()
                .map(field -> new FieldOption(field.key(), field.label(), field.required(), field.choices()))
                .toList();
        var ownerSetupMessage = !options.hasOwners() && "google".equals(roster.mode())
                ? CandidateOptions.OWNER_SETUP_MESSAGE : null;
        return new FormOptions(roster.mode(), desktop, runId, ownerSetupMessage, fields);
    }

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<RegistrationResult> register(@Valid @RequestBody RegisterRequest request) {
        var result = service.register(new CandidateRegistration(
                request.candidateId(), request.selections(), request.conditions(), request.notes()));
        return ResponseEntity.status(result.created() ? HttpStatus.CREATED : HttpStatus.CONFLICT)
                .body(new RegistrationResult(result.created() ? "registered" : "already-registered",
                        result.rowNumber(), roster.mode()));
    }

    @ExceptionHandler(CandidateRegistrationService.InvalidSelections.class)
    ResponseEntity<InvalidRequest> invalidSelections(CandidateRegistrationService.InvalidSelections exception) {
        return invalid(exception.fields());
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ResponseEntity<InvalidRequest> invalidBody(MethodArgumentNotValidException exception) {
        var fields = new LinkedHashMap<String, String>();
        exception.getBindingResult().getFieldErrors()
                .forEach(error -> fields.putIfAbsent(error.getField(), error.getDefaultMessage()));
        return invalid(fields);
    }

    private static ResponseEntity<InvalidRequest> invalid(Map<String, String> fields) {
        return ResponseEntity.badRequest().body(new InvalidRequest("입력 항목을 확인해 주세요.", fields));
    }

    record RegisterRequest(
            @NotBlank(message = "후보자 ID를 입력해 주세요.")
            @Pattern(regexp = "[0-9]{8}", message = "후보자 ID는 숫자 8자리여야 합니다.") String candidateId,
            @Size(max = 8, message = "선택 항목 수를 확인해 주세요.") Map<String, String> selections,
            @Size(max = 1500, message = "희망 조건은 1,500자까지 입력할 수 있습니다.") String conditions,
            @Size(max = 1500, message = "특이사항은 1,500자까지 입력할 수 있습니다.") String notes) {
    }

    record FieldOption(String key, String label, boolean required, List<String> choices) {
    }

    record FormOptions(String mode, boolean desktop, UUID runId, String ownerSetupMessage,
                       List<FieldOption> fields) {
    }

    record RegistrationResult(String status, int rowNumber, String mode) {
    }

    record InvalidRequest(String message, Map<String, String> fields) {
    }
}
