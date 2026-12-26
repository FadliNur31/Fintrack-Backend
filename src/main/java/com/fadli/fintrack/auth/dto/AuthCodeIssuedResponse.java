package com.fadli.fintrack.auth.dto;

public record AuthCodeIssuedResponse(
        String code,
        long expiresIn
) {
}
