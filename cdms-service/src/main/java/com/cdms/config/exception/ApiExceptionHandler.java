package com.cdms.config.exception;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.TransientDataAccessException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.orm.jpa.JpaSystemException;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Turns infrastructure trouble into "come back later" answers. Every sender (Excel client) treats
 * 429/503 as retryable and the write path is idempotent, so retrying is always safe.
 */
@RestControllerAdvice
public class ApiExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    @ExceptionHandler(OverloadedException.class)
    public ResponseEntity<ProblemDetail> overloaded(OverloadedException e) {
        return retryLater(HttpStatus.TOO_MANY_REQUESTS, e.getMessage(), 1);
    }

    /** JpaSystemException covers connection failures that Hibernate cannot classify more precisely. */
    @ExceptionHandler({DataAccessResourceFailureException.class, CannotCreateTransactionException.class,
            TransientDataAccessException.class, JpaSystemException.class})
    public ResponseEntity<ProblemDetail> databaseUnavailable(Exception e) {
        log.warn("Database unavailable: {}", e.toString());
        return retryLater(HttpStatus.SERVICE_UNAVAILABLE, "the database is temporarily unavailable, retry later", 5);
    }

    @ExceptionHandler(UpstreamUnavailableException.class)
    public ResponseEntity<ProblemDetail> upstreamUnavailable(UpstreamUnavailableException e) {
        return retryLater(HttpStatus.BAD_GATEWAY, e.getMessage(), 5);
    }

    private static ResponseEntity<ProblemDetail> retryLater(HttpStatus status, String detail, int seconds) {
        return ResponseEntity.status(status)
                .header(HttpHeaders.RETRY_AFTER, String.valueOf(seconds))
                .body(ProblemDetail.forStatusAndDetail(status, detail));
    }
}
