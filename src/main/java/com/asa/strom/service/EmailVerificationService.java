package com.asa.strom.service;

import com.asa.strom.model.User;
import com.mongodb.client.result.UpdateResult;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;

@Service
public class EmailVerificationService {
    private static final Duration TOKEN_LIFETIME = Duration.ofMinutes(30);
    private static final Duration RESEND_COOLDOWN = Duration.ofMinutes(1);
    private static final SecureRandom RANDOM = new SecureRandom();

    private final MongoTemplate mongo;
    private final VerificationMailer mailer;

    public EmailVerificationService(MongoTemplate mongo, VerificationMailer mailer) {
        this.mongo = mongo;
        this.mailer = mailer;
    }

    public Dispatch sendVerification(String userId) {
        if (!mailer.isConfigured()) return new Dispatch(false, false);

        byte[] random = new byte[32];
        RANDOM.nextBytes(random);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(random);
        String tokenHash = hash(token);
        Instant now = Instant.now();
        Criteria unverified = new Criteria().orOperator(
            Criteria.where("emailVerifiedAt").exists(false), Criteria.where("emailVerifiedAt").is(null));
        Criteria cooldownPassed = new Criteria().orOperator(
            Criteria.where("verificationLastSentAt").exists(false),
            Criteria.where("verificationLastSentAt").is(null),
            Criteria.where("verificationLastSentAt").lt(now.minus(RESEND_COOLDOWN)));
        Query eligible = Query.query(new Criteria().andOperator(
            Criteria.where("_id").is(userId),
            Criteria.where("email").exists(true).ne(null),
            unverified,
            cooldownPassed));
        Update update = new Update()
            .set("verificationTokenHash", tokenHash)
            .set("verificationExpiresAt", now.plus(TOKEN_LIFETIME))
            .set("verificationLastSentAt", now);
        User user = mongo.findAndModify(eligible, update, FindAndModifyOptions.options().returnNew(true), User.class);
        if (user == null) {
            User existing = mongo.findById(userId, User.class);
            boolean eligibleAccount = existing != null && !existing.isEmailVerified()
                && existing.getEmail() != null && !existing.getEmail().isBlank();
            return new Dispatch(false, eligibleAccount);
        }

        boolean sent = mailer.send(user.getEmail(), token, supportedLanguage(user.getPreferredLanguage()));
        return new Dispatch(sent, false);
    }

    public boolean attachEmail(String userId, String email, String language) {
        Criteria unverified = new Criteria().orOperator(
            Criteria.where("emailVerifiedAt").exists(false), Criteria.where("emailVerifiedAt").is(null));
        Criteria emailMissing = new Criteria().orOperator(
            Criteria.where("email").exists(false), Criteria.where("email").is(null));
        Query accountWithoutEmail = Query.query(new Criteria().andOperator(
            Criteria.where("_id").is(userId), unverified, emailMissing));
        UpdateResult result = mongo.updateFirst(accountWithoutEmail, new Update()
            .set("email", email)
            .set("preferredLanguage", supportedLanguage(language)), User.class);
        return result.getMatchedCount() == 1;
    }

    public boolean verify(String token) {
        if (token == null || token.isBlank() || token.length() > 128) return false;
        Instant now = Instant.now();
        Criteria unverified = new Criteria().orOperator(
            Criteria.where("emailVerifiedAt").exists(false), Criteria.where("emailVerifiedAt").is(null));
        Query matchingToken = Query.query(new Criteria().andOperator(
            Criteria.where("verificationTokenHash").is(hash(token)),
            Criteria.where("verificationExpiresAt").gt(now),
            unverified));
        Update consume = new Update()
            .set("emailVerifiedAt", now)
            .unset("verificationTokenHash")
            .unset("verificationExpiresAt")
            .unset("verificationLastSentAt");
        return mongo.updateFirst(matchingToken, consume, User.class).getModifiedCount() == 1;
    }

    private static String hash(String token) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(digest);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }

    private static String supportedLanguage(String language) {
        return "en".equals(language) || "ru".equals(language) ? language : "de";
    }

    public record Dispatch(boolean sent, boolean cooldown) {
    }
}