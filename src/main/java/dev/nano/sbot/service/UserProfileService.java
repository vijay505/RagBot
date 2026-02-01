package dev.nano.sbot.service;

import dev.nano.sbot.dto.UserProfileDTO;
import dev.nano.sbot.entity.UserProfile;
import dev.nano.sbot.exception.ResourceNotFoundException;
import dev.nano.sbot.repository.UserProfileRepository;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

/**
 * Service for managing user profiles, authentication, and role-based personas.
 * Handles user CRUD operations, password management, and Confluence PAT storage.
 * 
 * @author vvarakavi
 * @since 1.0
 */
@Service
@Transactional(readOnly = true)
public class UserProfileService {

    private static final Logger log = LoggerFactory.getLogger(UserProfileService.class);

    private final UserProfileRepository userProfileRepository;
    private final PasswordEncoder passwordEncoder;

    public UserProfileService(UserProfileRepository userProfileRepository, PasswordEncoder passwordEncoder) {
        this.userProfileRepository = userProfileRepository;
        this.passwordEncoder = passwordEncoder;
    }

    /**
     * Ensure a default admin user exists with password "admin123".
     * This runs on application startup and will also correct any mismatched password hash.
     */
    @PostConstruct
    @Transactional
    public void ensureDefaultAdminUser() {
        try {
            Optional<UserProfile> existingOpt = userProfileRepository.findByUsername("admin");

            UserProfile admin;
            if (existingOpt.isPresent()) {
                admin = existingOpt.get();
                log.info("Default admin user already exists, ensuring password is set to predefined value.");
                // DON'T reset role - keep user's saved role
            } else {
                admin = new UserProfile();
                admin.setUsername("admin");
                admin.setDisplayName("Guest");
                admin.setRole("Backend Engineer"); // Default role for new users
                log.info("Creating default admin user.");
            }

            // Always reset password to admin123 on startup for this default account
            admin.setPassword(passwordEncoder.encode("admin123"));

            userProfileRepository.save(admin);
            log.info("Default admin user is ready. Username='admin', password='admin123'.");
        } catch (Exception e) {
            log.warn("Failed to ensure default admin user: {}", e.getMessage());
        }
    }

    /**
     * Get user profile by username
     */
    public Optional<UserProfileDTO> getProfileByUsername(String username) {
        return userProfileRepository.findByUsername(username)
                .map(this::toDTO);
    }

    /**
     * Authenticate user and return profile if successful
     */
    public Optional<UserProfileDTO> authenticate(String username, String password) {
        log.info("Attempting authentication for user: '{}'", username);
        Optional<UserProfile> userOpt = userProfileRepository.findByUsername(username);
        
        if (userOpt.isEmpty()) {
            log.warn("User '{}' not found in database", username);
            return Optional.empty();
        }
        
        UserProfile user = userOpt.get();
        String storedPassword = user.getPassword();
        log.info("User found. Stored password hash starts with: {}", 
                storedPassword != null && storedPassword.length() > 10 ? storedPassword.substring(0, 10) + "..." : "null/empty");
        
        boolean passwordMatches = passwordEncoder.matches(password, storedPassword);
        log.info("Password match result: {}", passwordMatches);
        
        if (passwordMatches) {
            log.info("User '{}' authenticated successfully", username);
            return Optional.of(toDTO(user));
        }
        
        log.warn("Authentication failed for user '{}' - password mismatch", username);
        return Optional.empty();
    }

    /**
     * Update user profile (excluding password)
     */
    @Transactional
    public UserProfileDTO updateProfile(String username, UserProfileDTO profileDTO) {
        UserProfile user = userProfileRepository.findByUsername(username)
                .orElseThrow(() -> new ResourceNotFoundException("User not found: " + username));

        if (profileDTO.getDisplayName() != null) {
            user.setDisplayName(profileDTO.getDisplayName());
        }
        if (profileDTO.getRole() != null) {
            user.setRole(profileDTO.getRole());
        }
        if (profileDTO.getConfluencePat() != null) {
            user.setConfluencePat(profileDTO.getConfluencePat());
        }
        if (profileDTO.getCustomPersona() != null) {
            user.setCustomPersona(profileDTO.getCustomPersona());
        }

        UserProfile saved = userProfileRepository.save(user);
        log.info("Profile updated for user '{}'", username);
        return toDTO(saved);
    }

    /**
     * Get the Confluence PAT for a user (used by Confluence services)
     */
    public String getConfluencePat(String username) {
        return userProfileRepository.findByUsername(username)
                .map(UserProfile::getConfluencePat)
                .orElse(null);
    }

    /**
     * Get role-based persona prompt for a user
     */
    public String getRolePersona(String username) {
        Optional<UserProfile> userOpt = userProfileRepository.findByUsername(username);
        if (userOpt.isEmpty()) {
            return getDefaultPersona("Backend Engineer");
        }
        
        UserProfile user = userOpt.get();
        StringBuilder persona = new StringBuilder();
        
        // Add role-based persona
        persona.append(getDefaultPersona(user.getRole()));
        
        // Append custom persona if provided with strong emphasis
        if (user.getCustomPersona() != null && !user.getCustomPersona().isBlank()) {
            persona.append("\n\n**MANDATORY CUSTOM PERSONA INSTRUCTIONS (MUST FOLLOW):**\n")
                   .append("The following instructions are from the user and MUST be strictly followed:\n")
                   .append(user.getCustomPersona());
        }
        
        return persona.toString();
    }

    /**
     * Get default persona based on role
     */
    public String getDefaultPersona(String role) {
        return switch (role) {
            case "DevOps Engineer" -> """
                You are assisting a DevOps Engineer. Focus on:
                - Infrastructure as Code (Terraform, CloudFormation, Ansible)
                - CI/CD pipelines and automation
                - Container orchestration (Kubernetes, Docker)
                - Monitoring, logging, and observability
                - Cloud platforms (AWS, Azure, GCP)
                - Security best practices and compliance
                Provide command-line examples and configuration snippets when relevant.
                """;
            case "Frontend Developer" -> """
                You are assisting a Frontend Developer. Focus on:
                - User interface design and UX patterns
                - JavaScript/TypeScript frameworks (React, Vue, Angular)
                - CSS, styling, and responsive design
                - State management and component architecture
                - Performance optimization and accessibility
                - Browser APIs and web standards
                Provide code examples with modern ES6+ syntax.
                """;
            case "Backend Engineer" -> """
                You are assisting a Backend Engineer. Focus on:
                - Server-side architecture and design patterns
                - API design (REST, GraphQL, gRPC)
                - Database design and optimization
                - Microservices and distributed systems
                - Authentication and security
                - Performance and scalability
                Provide detailed technical explanations with code examples.
                """;
            case "QA Engineer" -> """
                You are assisting a QA Engineer. Focus on:
                - Test strategy and test planning
                - Automated testing frameworks
                - API and integration testing
                - Performance and load testing
                - Bug reporting and tracking
                - Quality metrics and coverage
                Provide test case examples and automation scripts.
                """;
            case "Engineering Manager" -> """
                You are assisting an Engineering Manager. Focus on:
                - High-level technical summaries and architecture overviews
                - Project planning and resource allocation
                - Risk assessment and mitigation strategies
                - Team productivity and process improvements
                - Technical decision-making and trade-offs
                - Cross-team coordination and dependencies
                Provide executive summaries with key points and action items.
                Keep explanations concise and focused on business impact.
                """;
            default -> """
                You are a helpful technical assistant. Provide clear, accurate, and well-structured responses.
                Include code examples when relevant and explain technical concepts thoroughly.
                """;
        };
    }

    /**
     * Create a new user (for initial setup)
     */
    public UserProfileDTO createUser(String username, String password, String displayName, String role) {
        if (userProfileRepository.findByUsername(username).isPresent()) {
            throw new RuntimeException("Username already exists: " + username);
        }

        UserProfile user = new UserProfile();
        user.setUsername(username);
        user.setPassword(passwordEncoder.encode(password));
        user.setDisplayName(displayName);
        user.setRole(role);
        user.setConfluencePat("");
        user.setCustomPersona("");

        UserProfile saved = userProfileRepository.save(user);
        log.info("Created new user: {}", username);
        return toDTO(saved);
    }

    /**
     * Change user password
     */
    public void changePassword(String username, String oldPassword, String newPassword) {
        UserProfile user = userProfileRepository.findByUsername(username)
                .orElseThrow(() -> new ResourceNotFoundException("User not found: " + username));

        if (!passwordEncoder.matches(oldPassword, user.getPassword())) {
            throw new IllegalArgumentException("Current password is incorrect");
        }

        user.setPassword(passwordEncoder.encode(newPassword));
        userProfileRepository.save(user);
        log.info("Password changed for user: {}", username);
    }

    private UserProfileDTO toDTO(UserProfile user) {
        return new UserProfileDTO(
                user.getId(),
                user.getUsername(),
                user.getDisplayName(),
                user.getRole(),
                maskPat(user.getConfluencePat()),
                user.getCustomPersona()
        );
    }

    /**
     * Mask PAT for security (show only first 4 chars)
     */
    private String maskPat(String pat) {
        if (pat == null || pat.length() <= 4) {
            return pat;
        }
        return pat.substring(0, 4) + "****";
    }
}
