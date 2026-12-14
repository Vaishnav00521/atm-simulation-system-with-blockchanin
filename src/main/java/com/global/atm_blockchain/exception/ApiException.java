package com.global.atm_blockchain.exception;

import org.springframework.http.HttpStatus;

/** An error whose message is written for the caller and is safe to send back. */
public class ApiException extends RuntimeException {

    private final HttpStatus status;
    private final String code;

    public ApiException(HttpStatus status, String message) {
        this(status, message, null);
    }

    /** With a fixed word the web app can act on, sent as "code". */
    public ApiException(HttpStatus status, String message, String code) {
        super(message);
        this.status = status;
        this.code = code;
    }

    public String getCode() {
        return code;
    }

    public HttpStatus getStatus() {
        return status;
    }
}
