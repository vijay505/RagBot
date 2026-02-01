package dev.nano.sbot.model;

import java.time.Instant;
import java.util.UUID;

/**
 * Represents a stored credential for external services (Confluence, ValueEdge, Git, etc.)
 */
public class Credential {

    private String id;
    private String userId;
    private CredentialProvider provider;
    private String label;
    private String token; // encrypted at rest
    private String baseUrl; // optional: provider-specific URL (e.g., Git repo URL)
    private Instant createdAt;
    private Instant updatedAt;

    public Credential() {
        this.id = UUID.randomUUID().toString();
        this.createdAt = Instant.now();
        this.updatedAt = Instant.now();
    }

    public Credential(String userId, CredentialProvider provider, String label, String token) {
        this();
        this.userId = userId;
        this.provider = provider;
        this.label = label;
        this.token = token;
    }

    // Getters and setters
    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getUserId() {
        return userId;
    }

    public void setUserId(String userId) {
        this.userId = userId;
    }

    public CredentialProvider getProvider() {
        return provider;
    }

    public void setProvider(CredentialProvider provider) {
        this.provider = provider;
    }

    public String getLabel() {
        return label;
    }

    public void setLabel(String label) {
        this.label = label;
    }

    public String getToken() {
        return token;
    }

    public void setToken(String token) {
        this.token = token;
        this.updatedAt = Instant.now();
    }

    public String getBaseUrl() {
        return baseUrl;
    }

    public void setBaseUrl(String baseUrl) {
        this.baseUrl = baseUrl;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(Instant updatedAt) {
        this.updatedAt = updatedAt;
    }

    /**
     * Returns a masked version of the token for display purposes.
     */
    public String getMaskedToken() {
        if (token == null || token.length() < 8) {
            return "****";
        }
        return token.substring(0, 4) + "****" + token.substring(token.length() - 4);
    }
}
