package com.asa.strom.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.restclient.autoconfigure.RestClientAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.io.IOException;
import java.util.stream.Stream;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

class VerificationMailerTest {
    private static final String API_KEY = "re_test_key";
    private static final String SENDER = "no-reply@edubasic.app";
    private static final String RECIPIENT = "student@example.test";
    private static final String TOKEN = "random_confirmation_token";
    private static final String CONFIRMATION_URL = "https://edubasic.app/#verify=" + TOKEN;

    @Test
    void createsMailerFromSpringManagedRestClientBuilderWithOrWithoutEmailConfiguration() {
        ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(RestClientAutoConfiguration.class))
            .withUserConfiguration(VerificationMailer.class);

        contextRunner.run(context -> {
            assertTrue(context.isRunning());
            assertFalse(context.getBean(VerificationMailer.class).isConfigured());
        });

        contextRunner.withPropertyValues(
            "app.email.resend-api-key=" + API_KEY,
            "app.email.from=" + SENDER
        ).run(context -> {
            assertTrue(context.isRunning());
            assertTrue(context.getBean(VerificationMailer.class).isConfigured());
        });
    }

    @ParameterizedTest
    @MethodSource("localizedMessages")
    void sendsAuthenticatedResendRequestWithLocalizedContent(String language, String subject, String bodyText) {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        VerificationMailer mailer = new VerificationMailer(builder.build(), API_KEY, SENDER, "https://edubasic.app/");

        server.expect(requestTo("https://api.resend.com/emails"))
            .andExpect(method(HttpMethod.POST))
            .andExpect(header("Authorization", "Bearer " + API_KEY))
            .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
            .andExpect(content().json("{\"from\":\"" + SENDER + "\",\"to\":[\"" + RECIPIENT
                + "\"],\"subject\":\"" + subject + "\"}"))
            .andExpect(content().string(containsString(CONFIRMATION_URL)))
            .andExpect(content().string(containsString(bodyText)))
            .andRespond(withSuccess("{\"id\":\"email-id\"}", MediaType.APPLICATION_JSON));

        assertTrue(mailer.isConfigured());
        assertTrue(mailer.send(RECIPIENT, TOKEN, language));
        server.verify();
    }

    @Test
    void missingCredentialsOrSenderDoesNotMakeAnHttpRequest() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        VerificationMailer mailer = new VerificationMailer(builder.build(), "", SENDER, "https://edubasic.app");

        assertFalse(mailer.isConfigured());
        assertFalse(mailer.send(RECIPIENT, TOKEN, "en"));
        server.verify();

        VerificationMailer missingSender = new VerificationMailer(RestClient.builder().build(), API_KEY, "", "https://edubasic.app");
        assertFalse(missingSender.isConfigured());
        assertFalse(missingSender.send(RECIPIENT, TOKEN, "en"));
    }

    @Test
    void providerRejectionIsReportedAsDeliveryFailure() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        VerificationMailer mailer = new VerificationMailer(builder.build(), API_KEY, SENDER, "https://edubasic.app");
        server.expect(requestTo("https://api.resend.com/emails"))
            .andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS).body("provider error"));

        assertFalse(mailer.send(RECIPIENT, TOKEN, "de"));
        server.verify();
    }

    @Test
    void networkFailureIsReportedWithoutExposingProviderDetails() throws IOException {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        VerificationMailer mailer = new VerificationMailer(builder.build(), API_KEY, SENDER, "https://edubasic.app");
        server.expect(requestTo("https://api.resend.com/emails"))
            .andRespond(withException(new IOException("simulated connection failure")));

        assertFalse(mailer.send(RECIPIENT, TOKEN, "ru"));
        server.verify();
    }

    private static Stream<String[]> localizedMessages() {
        return Stream.of(
            new String[] {"de", "Bestätige dein Elektriker-Konto", "Der Link ist 30 Minuten gültig"},
            new String[] {"en", "Confirm your Electrician account", "The link expires in 30 minutes"},
            new String[] {"ru", "Подтвердите аккаунт Электрика", "Ссылка действует 30 минут"}
        );
    }
}