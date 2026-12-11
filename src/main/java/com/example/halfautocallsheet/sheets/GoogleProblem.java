package com.example.halfautocallsheet.sheets;

import org.springframework.http.HttpStatus;

final class GoogleProblem extends RuntimeException {

    private final HttpStatus status;

    GoogleProblem(HttpStatus status, String message) {
        super(message);
        this.status = status;
    }

    HttpStatus status() {
        return status;
    }
}
