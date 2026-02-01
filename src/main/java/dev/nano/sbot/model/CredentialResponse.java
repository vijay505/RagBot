package dev.nano.sbot.model;

import java.time.Instant;

/**
 * DTO for returning credential info without exposing the raw token.
 */
public record CredentialResponse(
    String id,
    String userId,
    CredentialProvider provider,
    String label,
    String maskedToken,
    String baseUrl,
    Instant createdAt,
    Instant updatedAt
) {
    public static CredentialResponse from(Credential credential) {
        return new CredentialResponse(
            credential.getId(),
            credential.getUserId(),
            credential.getProvider(),
            credential.getLabel(),
            credential.getMaskedToken(),
            credential.getBaseUrl(),
            credential.getCreatedAt(),
            credential.getUpdatedAt()
        );
    }
}
