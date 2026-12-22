package com.asa.strom.observability;

import jakarta.servlet.http.HttpServletRequest;

import java.util.UUID;

public final class LoginTimingContext {
    public static final String REQUEST_ATTRIBUTE = LoginTimingContext.class.getName();

    private final String requestId = UUID.randomUUID().toString();
    private final long startedAtNanos = System.nanoTime();
    private final long uptimeMillis;
    private long controllerStartedAtNanos = -1L;
    private long controllerDurationNanos = -1L;
    private long userLookupNanos = -1L;
    private long passwordCheckNanos = -1L;
    private long verificationCheckNanos = -1L;
    private long tokenCreationNanos = -1L;
    private String outcome = "not_handled";

    public LoginTimingContext(long uptimeMillis) {
        this.uptimeMillis = uptimeMillis;
    }

    public static LoginTimingContext from(HttpServletRequest request) {
        Object value = request.getAttribute(REQUEST_ATTRIBUTE);
        return value instanceof LoginTimingContext context ? context : null;
    }

    public String requestId() { return requestId; }
    public long startedAtNanos() { return startedAtNanos; }
    public long uptimeMillis() { return uptimeMillis; }
    public long controllerStartedAtNanos() { return controllerStartedAtNanos; }
    public long controllerDurationNanos() { return controllerDurationNanos; }
    public long userLookupNanos() { return userLookupNanos; }
    public long passwordCheckNanos() { return passwordCheckNanos; }
    public long verificationCheckNanos() { return verificationCheckNanos; }
    public long tokenCreationNanos() { return tokenCreationNanos; }
    public String outcome() { return outcome; }

    public void startController() { controllerStartedAtNanos = System.nanoTime(); }

    public void finishController() {
        if (controllerStartedAtNanos >= 0L) {
            controllerDurationNanos = System.nanoTime() - controllerStartedAtNanos;
        }
    }

    public void recordUserLookup(long durationNanos) { userLookupNanos = durationNanos; }
    public void recordPasswordCheck(long durationNanos) { passwordCheckNanos = durationNanos; }
    public void recordVerificationCheck(long durationNanos) { verificationCheckNanos = durationNanos; }
    public void recordTokenCreation(long durationNanos) { tokenCreationNanos = durationNanos; }
    public void setOutcome(String outcome) { this.outcome = outcome; }
}