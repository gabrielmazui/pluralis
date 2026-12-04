package com.example.demo.auth;

import jakarta.mail.MessagingException;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.mail.MailException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;

@Service
public class AuthEmail {
    private final ObjectProvider<JavaMailSender> mail;
    private final String from;

    public AuthEmail(ObjectProvider<JavaMailSender> mail, @Value("${app.mail.from}") String from) {
        this.mail = mail;
        this.from = from;
    }

    JavaMailSender requireSender() {
        JavaMailSender sender = mail.getIfAvailable();
        if (sender == null || from.isBlank()) throw unavailable();
        return sender;
    }

    void sendCode(String email, EmailCodes.Purpose purpose, String code) {
        JavaMailSender sender = requireSender();
        MessageCopy copy = switch (purpose) {
            case LOGIN -> new MessageCopy("Seu código de acesso ao Pluralis",
                "Confirme seu acesso", "Digite este código na tela de acesso ao Pluralis.");
            case ATIVAR_2FA -> new MessageCopy("Ative a verificação em duas etapas no Pluralis",
                "Ative a verificação em duas etapas", "Digite este código na seção Segurança do seu perfil.");
            case RECUPERAR -> new MessageCopy("Redefinição de senha do Pluralis",
                "Redefina sua senha", "Digite este código na tela de recuperação para escolher uma nova senha.");
        };
        try {
            var message = sender.createMimeMessage();
            var helper = new MimeMessageHelper(message, true, StandardCharsets.UTF_8.name());
            helper.setFrom(from);
            helper.setTo(email);
            helper.setSubject(copy.subject());
            helper.setText(plainText(copy, code), html(copy, code));
            sender.send(message);
        } catch (MailException | MessagingException e) {
            throw unavailable();
        }
    }

    private String plainText(MessageCopy copy, String code) {
        return """
            Pluralis

            %s
            %s

            Código: %s
            Válido por 10 minutos. Não compartilhe este código.

            Se você não fez esta solicitação, pode ignorar este e-mail.
            """.formatted(copy.title(), copy.instruction(), code);
    }

    private String html(MessageCopy copy, String code) {
        return """
            <!doctype html>
            <html lang="pt-BR">
            <head>
              <meta charset="utf-8">
              <meta name="viewport" content="width=device-width, initial-scale=1">
              <title>Pluralis</title>
            </head>
            <body style="margin:0;background:#f8f4fb;color:#2c193b;font-family:Arial,sans-serif">
              <table role="presentation" width="100%%" cellspacing="0" cellpadding="0" bgcolor="#f8f4fb">
                <tr><td align="center" style="padding:32px 16px">
                  <table role="presentation" width="100%%" cellspacing="0" cellpadding="0" bgcolor="#ffffff"
                    style="max-width:520px;border:1px solid #e6d9f1;border-radius:20px">
                    <tr><td style="padding:24px 28px;border-bottom:1px solid #e6d9f1">
                      <span style="font-size:23px;font-weight:bold;color:#4e307c">Pluralis</span>
                    </td></tr>
                    <tr><td style="padding:28px">
                      <h1 style="margin:0 0 12px;font-size:24px;line-height:1.25">%s</h1>
                      <p style="margin:0 0 20px;color:#594765;font-size:16px;line-height:1.55">%s</p>
                      <table role="presentation" width="100%%" cellspacing="0" cellpadding="0">
                        <tr><td align="center" bgcolor="#f5effa"
                          style="padding:18px 12px;border-radius:12px;color:#4e307c">
                          <p style="margin:0 0 6px;font-size:13px;font-weight:bold">Seu código</p>
                          <p style="margin:0;font-family:Consolas,'Courier New',monospace;font-size:30px;
                            font-weight:bold;letter-spacing:5px">%s</p>
                        </td></tr>
                      </table>
                      <p style="margin:16px 0 0;color:#594765;font-size:14px;line-height:1.5">
                        Válido por <strong>10 minutos</strong>. Não compartilhe este código.
                      </p>
                    </td></tr>
                    <tr><td style="padding:18px 28px;border-top:1px solid #e6d9f1;color:#594765;
                      font-size:13px;line-height:1.5">
                      Se você não fez esta solicitação, pode ignorar este e-mail.
                    </td></tr>
                  </table>
                </td></tr>
              </table>
            </body>
            </html>
            """.formatted(copy.title(), copy.instruction(), code);
    }

    private record MessageCopy(String subject, String title, String instruction) {}

    private ResponseStatusException unavailable() {
        return new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Não foi possível enviar o código por e-mail");
    }
}
