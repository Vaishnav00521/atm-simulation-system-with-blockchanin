package com.global.atm_blockchain.exception;

import org.springframework.http.HttpStatus;

/** An error whose message is written for the caller and is safe to send back. */
public class ApiException extends RuntimeException {

    private final HttpStatus status;

    public ApiException(HttpStatus status, String message) {
        super(message);
        this.status = status;
    }

    public HttpStatus getStatus() {
        return status;
    }
}
