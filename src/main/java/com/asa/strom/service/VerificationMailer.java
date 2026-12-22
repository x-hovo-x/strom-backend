package com.asa.strom.service;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.time.Duration;
import java.util.List;

@Component
public class VerificationMailer {
    private static final String RESEND_EMAILS_URL = "https://api.resend.com/emails";

    private final RestClient resendClient;
    private final String apiKey;
    private final String senderAddress;
    private final String applicationUrl;

    @Autowired
    public VerificationMailer(
        RestClient.Builder restClientBuilder,
        @Value("${app.email.resend-api-key:}") String apiKey,
        @Value("${app.email.from:}") String senderAddress,
        @Value("${app.email.public-url:http://localhost:5173}") String applicationUrl
    ) {
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(Duration.ofSeconds(5));
        requestFactory.setReadTimeout(Duration.ofSeconds(5));
        this.resendClient = restClientBuilder.clone().requestFactory(requestFactory).build();
        this.apiKey = apiKey;
        this.senderAddress = senderAddress;
        this.applicationUrl = applicationUrl.replaceAll("/$", "");
    }

    VerificationMailer(RestClient resendClient, String apiKey, String senderAddress, String applicationUrl) {
        this.resendClient = resendClient;
        this.apiKey = apiKey;
        this.senderAddress = senderAddress;
        this.applicationUrl = applicationUrl.replaceAll("/$", "");
    }

    public boolean isConfigured() {
        return apiKey != null && !apiKey.isBlank() && senderAddress != null && !senderAddress.isBlank();
    }

    public boolean send(String recipient, String token, String language) {
        if (!isConfigured() || recipient == null || recipient.isBlank() || token == null || token.isBlank()) return false;

        String confirmationLink = applicationUrl + "/#verify=" + token;
        ResendEmail email = new ResendEmail(
            senderAddress,
            List.of(recipient),
            subject(language),
            body(language, confirmationLink)
        );
        try {
            Boolean accepted = resendClient.post()
                .uri(RESEND_EMAILS_URL)
                .headers(headers -> headers.setBearerAuth(apiKey))
                .contentType(MediaType.APPLICATION_JSON)
                .body(email)
                .exchange((request, response) -> response.getStatusCode().is2xxSuccessful());
            return Boolean.TRUE.equals(accepted);
        } catch (RestClientException exception) {
            return false;
        }
    }

    private static String subject(String language) {
        return switch (language) {
            case "en" -> "Confirm your Electrician account";
            case "ru" -> "Подтвердите аккаунт Электрика";
            default -> "Bestätige dein Elektriker-Konto";
        };
    }

    private static String body(String language, String confirmationLink) {
        return switch (language) {
            case "en" -> "To verify your email and activate your account, open this link:\n\n"
                + confirmationLink + "\n\nThe link expires in 30 minutes and can be used once. If you did not create this account, ignore this email.";
            case "ru" -> "Чтобы подтвердить адрес электронной почты и активировать аккаунт, открой эту ссылку:\n\n"
                + confirmationLink + "\n\nСсылка действует 30 минут и используется один раз. Если ты не создавал этот аккаунт, проигнорируй письмо.";
            default -> "Öffne diesen Link, um deine E-Mail-Adresse zu bestätigen und dein Konto zu aktivieren:\n\n"
                + confirmationLink + "\n\nDer Link ist 30 Minuten gültig und kann nur einmal verwendet werden. Wenn du dieses Konto nicht erstellt hast, ignoriere diese E-Mail.";
        };
    }

    private record ResendEmail(String from, List<String> to, String subject, String text) {
    }
}