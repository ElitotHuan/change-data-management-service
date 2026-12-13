package com.cdms.config.exception;

/** Vietful could not be reached (or kept failing) after all retries. */
public class UpstreamUnavailableException extends RuntimeException {

    public UpstreamUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
