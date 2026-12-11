package com.example.halfautocallsheet.sheets;

import java.util.Map;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
final class GoogleErrorHandler {

    @ExceptionHandler(GoogleProblem.class)
    ResponseEntity<Map<String, String>> handle(GoogleProblem exception) {
        return ResponseEntity.status(exception.status()).body(Map.of("message", exception.getMessage()));
    }
}
