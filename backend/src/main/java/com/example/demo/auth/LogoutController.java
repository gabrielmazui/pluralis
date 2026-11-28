package com.example.demo.auth;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
public class LogoutController {
    private final JwtRevocations revocations;

    public LogoutController(JwtRevocations revocations) {
        this.revocations = revocations;
    }

    @PostMapping("/api/auth/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void logout(@RequestHeader("Authorization") String authorization) {
        revocations.revoke(authorization.substring(7));
    }
}
