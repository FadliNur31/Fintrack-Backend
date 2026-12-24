package com.fadli.fintrack.dto;

public record AuthCodeIssuedResponse(
        String code,
        long expiresIn
) {
}
