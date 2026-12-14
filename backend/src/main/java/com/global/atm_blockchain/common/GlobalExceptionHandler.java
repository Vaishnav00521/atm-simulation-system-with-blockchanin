package com.global.atm_blockchain.common;

import org.springframework.dao.PessimisticLockingFailureException;
import com.global.atm_blockchain.audit.AuditLogService;
import com.global.atm_blockchain.payment.VelocityLimitExceededException;
import jakarta.servlet.http.HttpServletRequest;
import java.security.Principal;
import org.slf4j.Logger;
import org.springframework.beans.factory.ObjectProvider;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.util.stream.Collectors;

/**
 * Turns every exception into problem details. Only {@link ApiException} and validation
 * messages reach the caller; anything else is logged and answered with a generic message.
 * The parent class handles Spring's own exceptions (bad JSON, wrong method, and so on).
 */
@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    // Looked up when needed, so that slices of the application without a database can use this handler
    private final ObjectProvider<AuditLogService> audit;

    public GlobalExceptionHandler(ObjectProvider<AuditLogService> audit) {
        this.audit = audit;
    }

    @ExceptionHandler(ConfirmationFailed.class)
    public ProblemDetail handleFailedConfirmation(ConfirmationFailed ex, HttpServletRequest request) {
        Principal principal = request.getUserPrincipal();
        if (principal != null) {
            audit.ifAvailable(log -> log.logFailure(principal.getName(), "CONFIRMATION_FAILED",
                    request.getRequestURI() + ": " + ex.getMessage(), "system"));
        }
        return handleApiException(ex);
    }

    @ExceptionHandler(ApiException.class)
    public ProblemDetail handleApiException(ApiException ex) {
        ProblemDetail problem = Problems.of(ex.getStatus(), ex.getMessage());
        if (ex.getCode() != null) {
            problem.setProperty("code", ex.getCode());
        }
        return problem;
    }

    @ExceptionHandler(VelocityLimitExceededException.class)
    public ProblemDetail handleVelocityLimit(VelocityLimitExceededException ex) {
        log.warn("Velocity limit breach: {}", ex.getMessage());
        ProblemDetail problem = Problems.of(HttpStatus.TOO_MANY_REQUESTS, ex.getMessage());
        problem.setProperty("code", "VELOCITY_LIMIT_EXCEEDED");
        problem.setProperty("dailyUsed", ex.getDailyUsed());
        problem.setProperty("dailyLimit", ex.getDailyLimit());
        problem.setProperty("weeklyUsed", ex.getWeeklyUsed());
        problem.setProperty("weeklyLimit", ex.getWeeklyLimit());
        problem.setProperty("currency", ex.getCurrency());
        return problem;
    }

    /** Lock wait timeout or deadlock: nothing was changed, so the caller can simply retry. */
    @ExceptionHandler(PessimisticLockingFailureException.class)
    public ProblemDetail handleBusy(PessimisticLockingFailureException ex) {
        log.warn("Could not lock a row: {}", ex.getMessage());
        return Problems.of(HttpStatus.CONFLICT, "The account is busy. Please try again.");
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ProblemDetail handleAccessDenied(AccessDeniedException ex) {
        log.warn("Access denied: {}", ex.getMessage());
        return Problems.of(HttpStatus.FORBIDDEN, "You do not have permission to access this resource.");
    }

    @ExceptionHandler(Exception.class)
    public ProblemDetail handleUnexpected(Exception ex) {
        log.error("Unhandled exception", ex);
        return Problems.of(HttpStatus.INTERNAL_SERVER_ERROR, "An unexpected error occurred.");
    }

    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(
            MethodArgumentNotValidException ex, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        String message = ex.getBindingResult().getFieldErrors().stream()
                .map(error -> error.getField() + ": " + error.getDefaultMessage())
                .sorted()
                .collect(Collectors.joining("; "));
        ex.getBody().setDetail(message);
        return handleExceptionInternal(ex, ex.getBody(), headers, status, request);
    }

    @Override
    protected ResponseEntity<Object> handleExceptionInternal(
            Exception ex, Object body, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        ResponseEntity<Object> response = super.handleExceptionInternal(ex, body, headers, status, request);
        if (response != null && response.getBody() instanceof ProblemDetail problem) {
            if (ex instanceof NoResourceFoundException) {
                problem.setDetail("Not found");
            }
            Problems.decorate(problem);
        }
        return response;
    }
}
