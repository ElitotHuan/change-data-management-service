package com.cdms.config.exception;

import lombok.Getter;

/** Thrown when the service sheds load; mapped to HTTP 429 + Retry-After. */
@Getter
public class OverloadedException extends RuntimeException {

    public OverloadedException(String message) {
        super(message);
    }
}
