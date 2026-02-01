package dev.nano.sbot.controller;

import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import dev.nano.sbot.exception.ResourceNotFoundException;
import dev.nano.sbot.model.Credential;
import dev.nano.sbot.model.CredentialProvider;
import dev.nano.sbot.model.CredentialRequest;
import dev.nano.sbot.model.CredentialResponse;
import dev.nano.sbot.service.CredentialService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

/**
 * Controller for managing access tokens for external services.
 * Provides CRUD endpoints for Confluence, GitLab, and ValueEdge credentials.
 * 
 * @author vvarakavi
 * @since 1.0
 */
@RestController
@RequestMapping("/api/credentials")
@Tag(name = "Credentials", description = "Manage access tokens for external services")
public class CredentialController {

    private final CredentialService credentialService;

    // For now, use a simple header-based user ID; replace with proper auth later
    private static final String DEFAULT_USER = "default-user";

    public CredentialController(CredentialService credentialService) {
        this.credentialService = credentialService;
    }

    @Operation(summary = "List all supported credential providers")
    @GetMapping("/providers")
    public ResponseEntity<List<ProviderInfo>> getProviders() {
        List<ProviderInfo> providers = Arrays.stream(CredentialProvider.values())
                .map(p -> new ProviderInfo(p.name(), p.getDisplayName(), p.getDescription()))
                .collect(Collectors.toList());
        return ResponseEntity.ok(providers);
    }

    @Operation(summary = "Get all credentials for the current user")
    @GetMapping
    public ResponseEntity<List<CredentialResponse>> getCredentials(
            @RequestHeader(value = "X-User-Id", required = false) String userId) {
        String user = userId != null ? userId : DEFAULT_USER;
        List<CredentialResponse> credentials = credentialService.getCredentials(user).stream()
                .map(CredentialResponse::from)
                .collect(Collectors.toList());
        return ResponseEntity.ok(credentials);
    }

    @Operation(summary = "Get credentials filtered by provider")
    @GetMapping("/provider/{provider}")
    public ResponseEntity<List<CredentialResponse>> getCredentialsByProvider(
            @PathVariable CredentialProvider provider,
            @RequestHeader(value = "X-User-Id", required = false) String userId) {
        String user = userId != null ? userId : DEFAULT_USER;
        List<CredentialResponse> credentials = credentialService.getCredentialsByProvider(user, provider).stream()
                .map(CredentialResponse::from)
                .collect(Collectors.toList());
        return ResponseEntity.ok(credentials);
    }

    @Operation(summary = "Get a specific credential by ID")
    @GetMapping("/{id}")
    public ResponseEntity<CredentialResponse> getCredential(
            @PathVariable String id,
            @RequestHeader(value = "X-User-Id", required = false) String userId) {
        String user = userId != null ? userId : DEFAULT_USER;
        CredentialResponse response = credentialService.getCredentialById(user, id)
                .map(CredentialResponse::from)
                .orElseThrow(() -> new ResourceNotFoundException("Credential not found with id: " + id));
        return ResponseEntity.ok(response);
    }

    @Operation(summary = "Create a new credential")
    @PostMapping
    public ResponseEntity<CredentialResponse> createCredential(
            @RequestBody CredentialRequest request,
            @RequestHeader(value = "X-User-Id", required = false) String userId) {
        String user = userId != null ? userId : DEFAULT_USER;
        
        if (request.provider() == null || request.token() == null || request.token().isBlank()) {
            return ResponseEntity.badRequest().build();
        }
        
        Credential credential = credentialService.createCredential(user, request);
        return ResponseEntity.ok(CredentialResponse.from(credential));
    }

    @Operation(summary = "Update an existing credential")
    @PutMapping("/{id}")
    public ResponseEntity<CredentialResponse> updateCredential(
            @PathVariable String id,
            @RequestBody CredentialRequest request,
            @RequestHeader(value = "X-User-Id", required = false) String userId) {
        String user = userId != null ? userId : DEFAULT_USER;
        CredentialResponse response = credentialService.updateCredential(user, id, request)
                .map(CredentialResponse::from)
                .orElseThrow(() -> new ResourceNotFoundException("Credential not found with id: " + id));
        return ResponseEntity.ok(response);
    }

    @Operation(summary = "Delete a credential")
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteCredential(
            @PathVariable String id,
            @RequestHeader(value = "X-User-Id", required = false) String userId) {
        String user = userId != null ? userId : DEFAULT_USER;
        boolean deleted = credentialService.deleteCredential(user, id);
        if (!deleted) {
            throw new ResourceNotFoundException("Credential not found with id: " + id);
        }
        return ResponseEntity.ok().build();
    }

    // Helper record for provider info
    public record ProviderInfo(String id, String displayName, String description) {}
}
