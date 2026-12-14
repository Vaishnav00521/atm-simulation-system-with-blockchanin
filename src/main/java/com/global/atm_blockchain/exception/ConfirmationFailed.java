package com.global.atm_blockchain.exception;

import org.springframework.http.HttpStatus;

/**
 * A signed-in person did not prove again who they are: a wrong password or code before a
 * sensitive change. 403 rather than 401, since the session itself is fine. The exception
 * handler writes it to the audit log, outside the transaction that is rolled back.
 */
public class ConfirmationFailed extends ApiException {

    public ConfirmationFailed(String message) {
        super(HttpStatus.FORBIDDEN, message);
    }
}
