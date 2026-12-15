package com.global.atm_blockchain.common;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;

import java.io.IOException;

/**
 * The one error format (RFC 9457 problem details). "message" repeats "detail"
 * because that is the field the frontend reads.
 */
public final class Problems {

    private Problems() {}

    public static ProblemDetail of(HttpStatusCode status, String message) {
        return decorate(ProblemDetail.forStatusAndDetail(status, message));
    }

    /** Adds "message" and the request ID to a problem created elsewhere. */
    public static ProblemDetail decorate(ProblemDetail problem) {
        problem.setProperty("message", problem.getDetail());
        String requestId = MDC.get(RequestIdFilter.MDC_KEY);
        if (requestId != null) {
            problem.setProperty("requestId", requestId);
        }
        return problem;
    }

    /** For filters and interceptors, which answer before any controller runs. */
    public static void write(HttpServletResponse response, ObjectMapper mapper, HttpStatusCode status,
                             String message) throws IOException {
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        response.setCharacterEncoding("UTF-8");
        mapper.writeValue(response.getOutputStream(), of(status, message));
    }
}
