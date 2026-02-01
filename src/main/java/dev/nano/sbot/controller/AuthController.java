package dev.nano.sbot.controller;

import dev.nano.sbot.dto.LoginRequest;
import dev.nano.sbot.dto.LoginResponse;
import dev.nano.sbot.dto.UserProfileDTO;
import dev.nano.sbot.exception.ResourceNotFoundException;
import dev.nano.sbot.service.UserProfileService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Controller for user authentication and profile management.
 * Provides endpoints for login, registration, and profile operations.
 * 
 * @author vvarakavi
 * @since 1.0
 */
@RestController
@RequestMapping("/api/auth")
@Tag(name = "Authentication", description = "User authentication and profile management endpoints")
@CrossOrigin(origins = {"http://localhost:3000", "http://localhost:8080"})
public class AuthController {

    private static final Logger log = LoggerFactory.getLogger(AuthController.class);
    private final UserProfileService userProfileService;

    public AuthController(UserProfileService userProfileService) {
        this.userProfileService = userProfileService;
    }

    @PostMapping("/login")
    @Operation(summary = "User login", description = "Authenticate user and return profile with session token")
    public ResponseEntity<LoginResponse> login(@RequestBody LoginRequest request) {
        log.info("Login attempt for user: {}", request.getUsername());
        
        Optional<UserProfileDTO> profileOpt = userProfileService.authenticate(
                request.getUsername(), 
                request.getPassword()
        );

        if (profileOpt.isPresent()) {
            // Generate a simple session token (for production, use JWT)
            String token = UUID.randomUUID().toString();
            return ResponseEntity.ok(new LoginResponse(token, profileOpt.get()));
        } else {
            return ResponseEntity.status(401).body(new LoginResponse("Invalid username or password"));
        }
    }

    @GetMapping("/profile/{username}")
    @Operation(summary = "Get user profile", description = "Retrieve user profile by username")
    public ResponseEntity<UserProfileDTO> getProfile(@PathVariable String username) {
        UserProfileDTO profile = userProfileService.getProfileByUsername(username)
                .orElseThrow(() -> new ResourceNotFoundException("User not found: " + username));
        return ResponseEntity.ok(profile);
    }

    @PutMapping("/profile/{username}")
    @Operation(summary = "Update user profile", description = "Update user profile settings")
    public ResponseEntity<UserProfileDTO> updateProfile(
            @PathVariable String username,
            @RequestBody UserProfileDTO profileDTO) {
        UserProfileDTO updated = userProfileService.updateProfile(username, profileDTO);
        return ResponseEntity.ok(updated);
    }

    @PutMapping("/profile/{username}/pat")
    @Operation(summary = "Update Confluence PAT", description = "Update the Confluence Personal Access Token")
    public ResponseEntity<Map<String, String>> updateConfluencePat(
            @PathVariable String username,
            @RequestBody Map<String, String> request) {
        String pat = request.get("confluencePat");
        UserProfileDTO profileDTO = new UserProfileDTO();
        profileDTO.setConfluencePat(pat);
        userProfileService.updateProfile(username, profileDTO);
        return ResponseEntity.ok(Map.of("message", "Confluence PAT updated successfully"));
    }

    @GetMapping("/roles")
    @Operation(summary = "Get available roles", description = "Get list of available user roles")
    public ResponseEntity<String[]> getAvailableRoles() {
        String[] roles = {
            "DevOps Engineer",
            "Frontend Developer",
            "Backend Engineer",
            "QA Engineer",
            "Engineering Manager",
            "Solutions Architect"
        };
        return ResponseEntity.ok(roles);
    }

    @GetMapping("/persona/{username}")
    @Operation(summary = "Get user persona", description = "Get the combined role-based and custom persona for a user")
    public ResponseEntity<Map<String, String>> getUserPersona(@PathVariable String username) {
        String persona = userProfileService.getRolePersona(username);
        return ResponseEntity.ok(Map.of("persona", persona));
    }

    @PostMapping("/change-password")
    @Operation(summary = "Change password", description = "Change user password")
    public ResponseEntity<Map<String, String>> changePassword(@RequestBody Map<String, String> request) {
        try {
            String username = request.get("username");
            String oldPassword = request.get("oldPassword");
            String newPassword = request.get("newPassword");
            
            userProfileService.changePassword(username, oldPassword, newPassword);
            return ResponseEntity.ok(Map.of("message", "Password changed successfully"));
        } catch (RuntimeException e) {
            log.error("Error changing password: {}", e.getMessage());
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }
}
