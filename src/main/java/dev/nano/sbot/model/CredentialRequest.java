package dev.nano.sbot.model;

/**
 * DTO for creating or updating a credential.
 */
public record CredentialRequest(
    CredentialProvider provider,
    String label,
    String token,
    String baseUrl
) {}
