package com.asa.strom.observability;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.asa.strom.controller.AuthController;
import com.asa.strom.model.User;
import com.asa.strom.repository.UserRepository;
import com.asa.strom.security.JwtService;
import com.asa.strom.service.EmailVerificationService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.time.Instant;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class LoginTimingTest {
    private static final String USERNAME = "private-student-name";
    private static final String PASSWORD = "private-password";
    private static final String HASH = "private-password-hash";
    private static final String TOKEN = "private-jwt-token";
    private static final String EMAIL = "private-student@example.test";

    private final UserRepository userRepository = mock(UserRepository.class);
    private final PasswordEncoder passwordEncoder = mock(PasswordEncoder.class);
    private final JwtService jwtService = mock(JwtService.class);
    private final EmailVerificationService emailVerificationService = mock(EmailVerificationService.class);
    private final Logger timingLogger = (Logger) LoggerFactory.getLogger(LoginTimingFilter.class);
    private final ListAppender<ILoggingEvent> logAppender = new ListAppender<>();
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        logAppender.start();
        timingLogger.addAppender(logAppender);
        AuthController controller = new AuthController(userRepository, passwordEncoder, jwtService, emailVerificationService);
        mockMvc = MockMvcBuilders.standaloneSetup(controller)
            .setControllerAdvice(new TestExceptionHandler())
            .addFilters(new LoginTimingFilter())
            .build();
    }

    @AfterEach
    void tearDown() {
        timingLogger.detachAppender(logAppender);
        logAppender.stop();
    }

    @Test
    void logsCorrelatedSuccessfulLoginStagesWithoutCredentialsOrPersonalData() throws Exception {
        User user = verifiedUser();
        when(userRepository.findByUsername(USERNAME)).thenReturn(Optional.of(user));
        when(passwordEncoder.matches(PASSWORD, HASH)).thenReturn(true);
        when(jwtService.generateToken("user-id", USERNAME)).thenReturn(TOKEN);

        MvcResult result = mockMvc.perform(post("/api/auth/login")
                .contentType("application/json")
                .content(loginBody()))
            .andExpect(status().isOk())
            .andExpect(header().exists("X-Request-ID"))
            .andExpect(header().exists("Server-Timing"))
            .andReturn();

        String requestId = result.getResponse().getHeader("X-Request-ID");
        String serverTiming = result.getResponse().getHeader("Server-Timing");
        assertNotNull(requestId);
        assertTrue(serverTiming.contains("app;dur="));
        assertTrue(serverTiming.contains("user_lookup;dur="));
        assertTrue(serverTiming.contains("password_check;dur="));
        assertTrue(serverTiming.contains("token_creation;dur="));

        String logMessage = logMessage();
        assertTrue(logMessage.contains("login_timing request_id=" + requestId));
        assertTrue(logMessage.contains("outcome=success"));
        assertNoSensitiveValues(logMessage);
    }

    @Test
    void recordsRejectedCredentialsAndDoesNotRunLaterStages() throws Exception {
        when(userRepository.findByUsername(USERNAME)).thenReturn(Optional.empty());

        mockMvc.perform(post("/api/auth/login")
                .contentType("application/json")
                .content(loginBody()))
            .andExpect(status().isUnauthorized())
            .andExpect(header().exists("X-Request-ID"))
            .andExpect(header().string("Server-Timing", org.hamcrest.Matchers.containsString("user_lookup;dur=")));

        String logMessage = logMessage();
        assertTrue(logMessage.contains("status=401"));
        assertTrue(logMessage.contains("outcome=invalid_credentials"));
        assertTrue(logMessage.contains("password_check_ms=not_run"));
        assertNoSensitiveValues(logMessage);
    }

    @Test
    void logsDependencyFailuresWithoutExceptionDetailsAndReturnsServerError() throws Exception {
        doThrow(new IllegalStateException("private database failure detail"))
            .when(userRepository).findByUsername(USERNAME);

        mockMvc.perform(post("/api/auth/login")
                .contentType("application/json")
                .content(loginBody()))
            .andExpect(status().isInternalServerError())
            .andExpect(header().exists("X-Request-ID"))
            .andExpect(header().exists("Server-Timing"));

        String logMessage = logMessage();
        assertTrue(logMessage.contains("outcome=server_error"));
        assertTrue(logMessage.contains("user_lookup_ms="));
        assertFalse(logMessage.contains("private database failure detail"));
        assertNoSensitiveValues(logMessage);
    }

    private User verifiedUser() {
        User user = new User(USERNAME, HASH, "Learner", EMAIL, "en");
        user.setId("user-id");
        user.setEmailVerifiedAt(Instant.now());
        return user;
    }

    private String loginBody() {
        return "{\"username\":\"" + USERNAME + "\",\"password\":\"" + PASSWORD + "\"}";
    }

    private String logMessage() {
        return logAppender.list.stream().map(ILoggingEvent::getFormattedMessage).reduce("", (left, right) -> left + "\n" + right);
    }

    private void assertNoSensitiveValues(String logMessage) {
        assertFalse(logMessage.contains(USERNAME));
        assertFalse(logMessage.contains(PASSWORD));
        assertFalse(logMessage.contains(HASH));
        assertFalse(logMessage.contains(TOKEN));
        assertFalse(logMessage.contains(EMAIL));
    }

    @RestControllerAdvice
    static class TestExceptionHandler {
        @ExceptionHandler(IllegalStateException.class)
        @ResponseStatus(HttpStatus.INTERNAL_SERVER_ERROR)
        Map<String, String> handleDependencyFailure() {
            return Map.of("error", "internal_error");
        }
    }
}