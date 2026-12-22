package com.asa.strom.service;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Component;

@Component
public class VerificationMailer {
    private final ObjectProvider<JavaMailSender> mailSenders;
    private final String senderAddress;
    private final String applicationUrl;
    private final String smtpHost;

    public VerificationMailer(
        ObjectProvider<JavaMailSender> mailSenders,
        @Value("${app.email.from:}") String senderAddress,
        @Value("${app.email.public-url:http://localhost:5173}") String applicationUrl,
        @Value("${spring.mail.host:}") String smtpHost
    ) {
        this.mailSenders = mailSenders;
        this.senderAddress = senderAddress;
        this.applicationUrl = applicationUrl.replaceAll("/$", "");
        this.smtpHost = smtpHost;
    }

    public boolean isConfigured() {
        return !smtpHost.isBlank() && !senderAddress.isBlank() && mailSenders.getIfAvailable() != null;
    }

    public boolean send(String recipient, String token, String language) {
        JavaMailSender mailSender = mailSenders.getIfAvailable();
        if (mailSender == null || smtpHost.isBlank() || senderAddress.isBlank()) return false;

        String confirmationLink = applicationUrl + "/#verify=" + token;
        SimpleMailMessage message = new SimpleMailMessage();
        message.setFrom(senderAddress);
        message.setTo(recipient);
        message.setSubject(switch (language) {
            case "en" -> "Confirm your Electrician account";
            case "ru" -> "Подтвердите аккаунт Электрика";
            default -> "Bestätige dein Elektriker-Konto";
        });
        message.setText(switch (language) {
            case "en" -> "To verify your email and activate your account, open this link:\n\n"
                + confirmationLink + "\n\nThe link expires in 30 minutes and can be used once. If you did not create this account, ignore this email.";
            case "ru" -> "Чтобы подтвердить адрес электронной почты и активировать аккаунт, открой эту ссылку:\n\n"
                + confirmationLink + "\n\nСсылка действует 30 минут и используется один раз. Если ты не создавал этот аккаунт, проигнорируй письмо.";
            default -> "Öffne diesen Link, um deine E-Mail-Adresse zu bestätigen und dein Konto zu aktivieren:\n\n"
                + confirmationLink + "\n\nDer Link ist 30 Minuten gültig und kann nur einmal verwendet werden. Wenn du dieses Konto nicht erstellt hast, ignoriere diese E-Mail.";
        });
        try {
            mailSender.send(message);
            return true;
        } catch (MailException exception) {
            return false;
        }
    }
}