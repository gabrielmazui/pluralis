package com.example.demo.auth;

import jakarta.mail.Multipart;
import jakarta.mail.Part;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mail.javamail.JavaMailSender;

import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AuthEmailTest {
    @Test
    void recoveryEmailOffersHtmlAndPlainTextWithTheSameCode() throws Exception {
        var message = new MimeMessage(Session.getInstance(new Properties()));
        var sender = mock(JavaMailSender.class);
        when(sender.createMimeMessage()).thenReturn(message);
        ObjectProvider<JavaMailSender> mail = new ObjectProvider<>() {
            @Override
            public JavaMailSender getIfAvailable() {
                return sender;
            }
        };

        new AuthEmail(mail, "nao-responda@pluralis.test")
            .sendCode("pessoa@pluralis.test", EmailCodes.Purpose.RECUPERAR, "083214");

        verify(sender).send(message);
        message.saveChanges();
        assertEquals("Redefinição de senha do Pluralis", message.getSubject());
        Part alternative = findPart(message, "multipart/alternative");
        assertNotNull(alternative);
        Multipart versions = (Multipart) alternative.getContent();
        assertTrue(versions.getBodyPart(0).isMimeType("text/plain"));
        assertTrue(versions.getBodyPart(1).isMimeType("text/html"));
        assertTrue(versions.getBodyPart(0).getContent().toString().contains("083214"));
        assertTrue(versions.getBodyPart(1).getContent().toString().contains("083214"));
    }

    private Part findPart(Part part, String mimeType) throws Exception {
        if (part.isMimeType(mimeType)) return part;
        if (part.getContent() instanceof Multipart multipart) {
            for (int i = 0; i < multipart.getCount(); i++) {
                Part match = findPart(multipart.getBodyPart(i), mimeType);
                if (match != null) return match;
            }
        }
        return null;
    }
}
