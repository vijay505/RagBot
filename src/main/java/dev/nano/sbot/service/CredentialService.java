package dev.nano.sbot.service;

import dev.nano.sbot.model.Credential;
import dev.nano.sbot.model.CredentialProvider;
import dev.nano.sbot.model.CredentialRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import javax.crypto.Cipher;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

/**
 * Service for managing user credentials with AES encryption.
 * Handles secure storage and retrieval of API tokens and credentials.
 * 
 * @author vvarakavi
 * @since 1.0
 */
@Service
public class CredentialService {

    private static final Logger log = LoggerFactory.getLogger(CredentialService.class);

    // In-memory store: userId -> list of credentials
    private final Map<String, List<Credential>> credentialStore = new ConcurrentHashMap<>();

    // Simple encryption key (in production, use a proper key management system)
    private static final String ENCRYPTION_KEY = "RagBotSecretK3y!"; // 16 bytes for AES-128
    private static final String ALGORITHM = "AES";

    /**
     * Get all credentials for a user (tokens are stored encrypted).
     */
    public List<Credential> getCredentials(String userId) {
        return credentialStore.getOrDefault(userId, new ArrayList<>());
    }

    /**
     * Get credentials filtered by provider.
     */
    public List<Credential> getCredentialsByProvider(String userId, CredentialProvider provider) {
        return getCredentials(userId).stream()
                .filter(c -> c.getProvider() == provider)
                .collect(Collectors.toList());
    }

    /**
     * Get a specific credential by ID.
     */
    public Optional<Credential> getCredentialById(String userId, String credentialId) {
        return getCredentials(userId).stream()
                .filter(c -> c.getId().equals(credentialId))
                .findFirst();
    }

    /**
     * Create a new credential.
     */
    public Credential createCredential(String userId, CredentialRequest request) {
        Credential credential = new Credential();
        credential.setUserId(userId);
        credential.setProvider(request.provider());
        credential.setLabel(request.label());
        credential.setToken(encrypt(request.token()));
        credential.setBaseUrl(request.baseUrl());

        credentialStore.computeIfAbsent(userId, k -> new ArrayList<>()).add(credential);
        log.info("Created credential '{}' for provider {} (user: {})", request.label(), request.provider(), userId);

        return credential;
    }

    /**
     * Update an existing credential.
     */
    public Optional<Credential> updateCredential(String userId, String credentialId, CredentialRequest request) {
        Optional<Credential> existing = getCredentialById(userId, credentialId);
        if (existing.isPresent()) {
            Credential credential = existing.get();
            credential.setLabel(request.label());
            if (request.token() != null && !request.token().isBlank()) {
                credential.setToken(encrypt(request.token()));
            }
            credential.setBaseUrl(request.baseUrl());
            log.info("Updated credential '{}' (id: {})", request.label(), credentialId);
        }
        return existing;
    }

    /**
     * Delete a credential.
     */
    public boolean deleteCredential(String userId, String credentialId) {
        List<Credential> userCredentials = credentialStore.get(userId);
        if (userCredentials != null) {
            boolean removed = userCredentials.removeIf(c -> c.getId().equals(credentialId));
            if (removed) {
                log.info("Deleted credential {} for user {}", credentialId, userId);
            }
            return removed;
        }
        return false;
    }

    /**
     * Get the decrypted token for a credential (used internally when making API calls).
     */
    public String getDecryptedToken(String userId, String credentialId) {
        return getCredentialById(userId, credentialId)
                .map(c -> decrypt(c.getToken()))
                .orElse(null);
    }

    /**
     * Get the decrypted token by provider (returns first matching credential).
     */
    public String getDecryptedTokenByProvider(String userId, CredentialProvider provider) {
        return getCredentialsByProvider(userId, provider).stream()
                .findFirst()
                .map(c -> decrypt(c.getToken()))
                .orElse(null);
    }

    // Basic AES encryption (for demonstration; use stronger methods in production)
    private String encrypt(String value) {
        if (value == null || value.isBlank()) {
            return value;
        }
        try {
            SecretKeySpec keySpec = new SecretKeySpec(ENCRYPTION_KEY.getBytes(StandardCharsets.UTF_8), ALGORITHM);
            Cipher cipher = Cipher.getInstance(ALGORITHM);
            cipher.init(Cipher.ENCRYPT_MODE, keySpec);
            byte[] encrypted = cipher.doFinal(value.getBytes(StandardCharsets.UTF_8));
            return Base64.getEncoder().encodeToString(encrypted);
        } catch (Exception e) {
            log.error("Encryption failed", e);
            return value; // Fallback to plaintext if encryption fails
        }
    }

    private String decrypt(String encrypted) {
        if (encrypted == null || encrypted.isBlank()) {
            return encrypted;
        }
        try {
            SecretKeySpec keySpec = new SecretKeySpec(ENCRYPTION_KEY.getBytes(StandardCharsets.UTF_8), ALGORITHM);
            Cipher cipher = Cipher.getInstance(ALGORITHM);
            cipher.init(Cipher.DECRYPT_MODE, keySpec);
            byte[] decoded = Base64.getDecoder().decode(encrypted);
            byte[] decrypted = cipher.doFinal(decoded);
            return new String(decrypted, StandardCharsets.UTF_8);
        } catch (Exception e) {
            log.error("Decryption failed", e);
            return encrypted; // Return as-is if decryption fails
        }
    }
}
