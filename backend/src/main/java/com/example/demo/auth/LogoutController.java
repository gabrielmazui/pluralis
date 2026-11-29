package com.example.demo.auth;

import org.springframework.http.HttpStatus;
import org.springframework.http.HttpHeaders;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.bind.annotation.*;

@RestController
public class LogoutController {
    private final JwtRevocations revocations;
    private final SessionCookie sessionCookie;

    public LogoutController(JwtRevocations revocations, SessionCookie sessionCookie) {
        this.revocations = revocations;
        this.sessionCookie = sessionCookie;
    }

    @PostMapping("/api/auth/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void logout(HttpServletRequest request, HttpServletResponse response) {
        revocations.revoke(SessionCookie.token(request));
        response.addHeader(HttpHeaders.SET_COOKIE, sessionCookie.create("", 0).toString());
    }
}
