package com.asa.strom.security;

import com.asa.strom.model.User;
import com.asa.strom.repository.UserRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

import java.util.Locale;

@Component
public class AdminBootstrap implements ApplicationRunner {
    private final UserRepository users;
    private final String bootstrapEmail;

    public AdminBootstrap(UserRepository users, @Value("${app.security.bootstrap-admin-email:}") String bootstrapEmail) {
        this.users = users;
        this.bootstrapEmail = bootstrapEmail;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (bootstrapEmail == null || bootstrapEmail.isBlank()) return;
        String normalizedEmail = bootstrapEmail.trim().toLowerCase(Locale.ROOT);
        User user = users.findByEmailIgnoreCase(normalizedEmail)
            .orElseThrow(() -> new IllegalStateException("BOOTSTRAP_ADMIN_EMAIL must match an existing registered account"));
        if (!user.isEmailVerified()) {
            throw new IllegalStateException("The account selected by BOOTSTRAP_ADMIN_EMAIL must have a verified email");
        }
        if (!user.getRoles().contains("ADMIN")) {
            user.addRole("ADMIN");
            users.save(user);
        }
    }
}