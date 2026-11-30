package com.example.demo.auth;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;

import java.time.Duration;

@Component
public class SessionCookie {
    public static final String NAME = "pluralis_session";
    public static final String REFRESH_NAME = "pluralis_refresh";
    private final boolean secure;

    public SessionCookie(@Value("${app.session.cookie-secure}") boolean secure) {
        this.secure = secure;
    }

    public ResponseCookie create(String value, long seconds) {
        return ResponseCookie.from(NAME, value).path("/api").httpOnly(true)
            .secure(secure).sameSite("Lax").maxAge(Duration.ofSeconds(seconds)).build();
    }

    public ResponseCookie refresh(String value, long seconds) {
        return ResponseCookie.from(REFRESH_NAME, value).path("/api/auth").httpOnly(true)
            .secure(secure).sameSite("Lax").maxAge(Duration.ofSeconds(seconds)).build();
    }

    static String token(HttpServletRequest request) {
        if (request.getCookies() != null) {
            for (Cookie cookie : request.getCookies()) {
                if (NAME.equals(cookie.getName())) return cookie.getValue();
            }
        }
        String header = request.getHeader("Authorization");
        return header != null && header.startsWith("Bearer ") ? header.substring(7) : null;
    }
}
