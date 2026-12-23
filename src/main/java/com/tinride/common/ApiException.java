package com.tinride.common;

import org.springframework.http.HttpStatus;

/** A failure the user can act on: its message goes back in the envelope as it is. */
public class ApiException extends RuntimeException {

    private final HttpStatus status;

    public ApiException(HttpStatus status, String message) {
        super(message);
        this.status = status;
    }

    public HttpStatus status() {
        return status;
    }
}
