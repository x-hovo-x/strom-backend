package com.asa.strom.observability;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.jspecify.annotations.NonNull;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.util.Locale;

public final class LoginTimingFilter extends OncePerRequestFilter {
    private static final Logger LOGGER = LoggerFactory.getLogger(LoginTimingFilter.class);

    @Override
    protected boolean shouldNotFilter(@NonNull HttpServletRequest request) {
        String path = request.getServletPath();
        if (path == null || path.isBlank()) path = request.getRequestURI();
        return !"POST".equalsIgnoreCase(request.getMethod()) || !"/api/auth/login".equals(path);
    }

    @Override
    protected void doFilterInternal(
        HttpServletRequest request,
        @NonNull HttpServletResponse response,
        @NonNull FilterChain filterChain
    ) throws ServletException, IOException {
        LoginTimingContext context = new LoginTimingContext(ManagementFactory.getRuntimeMXBean().getUptime());
        request.setAttribute(LoginTimingContext.REQUEST_ATTRIBUTE, context);
        response.setHeader("X-Request-ID", context.requestId());
        response.setHeader("Server-Timing", "app;dur=0");

        try {
            filterChain.doFilter(request, response);
        } catch (IOException | ServletException | RuntimeException exception) {
            context.setOutcome("server_error");
            if (!response.isCommitted()) response.setStatus(HttpServletResponse.SC_INTERNAL_SERVER_ERROR);
            throw exception;
        } finally {
            long totalNanos = System.nanoTime() - context.startedAtNanos();
            long preControllerNanos = context.controllerStartedAtNanos() < 0L
                ? -1L : context.controllerStartedAtNanos() - context.startedAtNanos();
            long controllerNanos = context.controllerDurationNanos();
            if (!response.isCommitted()) {
                response.setHeader("X-Request-ID", context.requestId());
                response.setHeader("Server-Timing", serverTiming(context, totalNanos));
            }
            LOGGER.info(
                "login_timing request_id={} status={} outcome={} total_ms={} pre_controller_ms={} controller_ms={} user_lookup_ms={} password_check_ms={} email_check_ms={} token_creation_ms={} uptime_ms={}",
                context.requestId(),
                response.getStatus(),
                context.outcome(),
                milliseconds(totalNanos),
                milliseconds(preControllerNanos),
                milliseconds(controllerNanos),
                milliseconds(context.userLookupNanos()),
                milliseconds(context.passwordCheckNanos()),
                milliseconds(context.verificationCheckNanos()),
                milliseconds(context.tokenCreationNanos()),
                context.uptimeMillis()
            );
        }
    }

    public static String serverTiming(LoginTimingContext context) {
        return serverTiming(context, System.nanoTime() - context.startedAtNanos());
    }

    private static String serverTiming(LoginTimingContext context, long totalNanos) {
        long preControllerNanos = context.controllerStartedAtNanos() < 0L
            ? -1L : context.controllerStartedAtNanos() - context.startedAtNanos();
        long controllerNanos = context.controllerDurationNanos();
        if (controllerNanos < 0L && context.controllerStartedAtNanos() >= 0L) {
            controllerNanos = System.nanoTime() - context.controllerStartedAtNanos();
        }
        StringBuilder timing = new StringBuilder("app;dur=").append(milliseconds(totalNanos));
        appendStage(timing, "pre_controller", preControllerNanos);
        appendStage(timing, "controller", controllerNanos);
        appendStage(timing, "user_lookup", context.userLookupNanos());
        appendStage(timing, "password_check", context.passwordCheckNanos());
        appendStage(timing, "email_check", context.verificationCheckNanos());
        appendStage(timing, "token_creation", context.tokenCreationNanos());
        return timing.toString();
    }

    private static void appendStage(StringBuilder timing, String name, long durationNanos) {
        if (durationNanos >= 0L) {
            timing.append(", ").append(name).append(";dur=").append(milliseconds(durationNanos));
        }
    }

    private static String milliseconds(long durationNanos) {
        if (durationNanos < 0L) return "not_run";
        return String.format(Locale.ROOT, "%.2f", durationNanos / 1_000_000.0);
    }
}