package com.example.demo.auth;

import io.jsonwebtoken.JwtException;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpHeaders;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.bind.annotation.*;

@RestController
public class LogoutController {
    private final JwtRevocations revocations;
    private final SessionCookie sessionCookie;
    private final RememberedSessions rememberedSessions;

    public LogoutController(JwtRevocations revocations, SessionCookie sessionCookie, RememberedSessions rememberedSessions) {
        this.revocations = revocations;
        this.sessionCookie = sessionCookie;
        this.rememberedSessions = rememberedSessions;
    }

    @PostMapping("/api/auth/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void logout(HttpServletRequest request, HttpServletResponse response,
                       @CookieValue(name = SessionCookie.REFRESH_NAME, required = false) String refreshToken) {
        String token = SessionCookie.token(request);
        if (token != null) {
            try {
                revocations.revoke(token);
            } catch (JwtException | IllegalArgumentException ignored) {
                // A sessão pode já ter expirado, mas a renovação ainda precisa ser revogada.
            }
        }
        rememberedSessions.revoke(refreshToken);
        response.addHeader(HttpHeaders.SET_COOKIE, sessionCookie.create("", 0).toString());
        response.addHeader(HttpHeaders.SET_COOKIE, sessionCookie.refresh("", 0).toString());
    }
}
