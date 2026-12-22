package com.asa.strom.service;

import com.asa.strom.model.User;
import com.mongodb.client.result.UpdateResult;
import org.bson.Document;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class EmailVerificationServiceTest {
    @Mock private MongoTemplate mongo;
    @Mock private VerificationMailer mailer;
    @InjectMocks private EmailVerificationService service;

    @Test
    void dispatchesHighEntropyTokenButStoresOnlyItsHashAndExpiry() {
        User user = new User("learner", "hash", "Learner", "learner@example.test", "ru");
        user.setId("user-1");
        when(mailer.isConfigured()).thenReturn(true);
        when(mongo.findAndModify(any(Query.class), any(Update.class), any(FindAndModifyOptions.class), eq(User.class))).thenReturn(user);
        when(mailer.send(eq(user.getEmail()), anyString(), eq("ru"))).thenReturn(true);

        EmailVerificationService.Dispatch dispatch = service.sendVerification(user.getId());

        assertTrue(dispatch.sent());
        assertFalse(dispatch.cooldown());
        ArgumentCaptor<String> token = ArgumentCaptor.forClass(String.class);
        verify(mailer).send(eq(user.getEmail()), token.capture(), eq("ru"));
        assertTrue(token.getValue().matches("[A-Za-z0-9_-]{40,50}"));

        ArgumentCaptor<Query> query = ArgumentCaptor.forClass(Query.class);
        ArgumentCaptor<Update> update = ArgumentCaptor.forClass(Update.class);
        verify(mongo).findAndModify(query.capture(), update.capture(), any(FindAndModifyOptions.class), eq(User.class));
        String queryJson = query.getValue().getQueryObject().toString();
        Document updateDocument = update.getValue().getUpdateObject();
        assertTrue(queryJson.contains("emailVerifiedAt"));
        assertFalse(queryJson.contains(token.getValue()));
        assertTrue(updateDocument.toString().contains("verificationTokenHash"));
        assertFalse(updateDocument.toString().contains(token.getValue()));
        assertTrue(updateDocument.toString().contains("verificationExpiresAt"));
    }

    @Test
    void resendCooldownIsReportedWhenAtomicClaimFindsNoEligibleUpdate() {
        User user = new User("learner", "hash", "Learner", "learner@example.test", "de");
        user.setId("user-1");
        when(mailer.isConfigured()).thenReturn(true);
        when(mongo.findAndModify(any(Query.class), any(Update.class), any(FindAndModifyOptions.class), eq(User.class))).thenReturn(null);
        when(mongo.findById("user-1", User.class)).thenReturn(user);

        EmailVerificationService.Dispatch dispatch = service.sendVerification(user.getId());

        assertFalse(dispatch.sent());
        assertTrue(dispatch.cooldown());
        verify(mailer, never()).send(anyString(), anyString(), anyString());
    }

    @Test
    void verificationRequiresAnUnexpiredMatchingTokenAndConsumesItOnce() {
        when(mongo.updateFirst(any(Query.class), any(Update.class), eq(User.class)))
            .thenReturn(UpdateResult.acknowledged(1, 1L, null), UpdateResult.acknowledged(0, 0L, null));

        assertTrue(service.verify("a-long-random-confirmation-token"));
        assertFalse(service.verify("a-long-random-confirmation-token"));

        ArgumentCaptor<Query> query = ArgumentCaptor.forClass(Query.class);
        ArgumentCaptor<Update> update = ArgumentCaptor.forClass(Update.class);
        verify(mongo, times(2)).updateFirst(query.capture(), update.capture(), eq(User.class));
        assertTrue(query.getAllValues().getFirst().getQueryObject().toString().contains("verificationExpiresAt"));
        assertTrue(update.getAllValues().getFirst().getUpdateObject().toString().contains("$unset"));
    }

    @Test
    void unconfiguredMailDoesNotIssueOrPersistAUsableToken() {
        when(mailer.isConfigured()).thenReturn(false);

        EmailVerificationService.Dispatch dispatch = service.sendVerification("user-1");

        assertFalse(dispatch.sent());
        assertFalse(dispatch.cooldown());
        verify(mailer).isConfigured();
        verifyNoInteractions(mongo);
    }

    @Test
    void legacyEmailAttachmentOnlyUpdatesAccountsWithoutAnExistingEmail() {
        when(mongo.updateFirst(any(Query.class), any(Update.class), eq(User.class)))
            .thenReturn(UpdateResult.acknowledged(1, 1L, null));

        assertTrue(service.attachEmail("user-1", "learner@example.test", "en"));

        ArgumentCaptor<Query> query = ArgumentCaptor.forClass(Query.class);
        ArgumentCaptor<Update> update = ArgumentCaptor.forClass(Update.class);
        verify(mongo).updateFirst(query.capture(), update.capture(), eq(User.class));
        assertTrue(query.getValue().getQueryObject().toString().contains("email"));
        assertTrue(update.getValue().getUpdateObject().toString().contains("learner@example.test"));
    }
}