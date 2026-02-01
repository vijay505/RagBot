package dev.nano.sbot.dto;

/**
 * DTO for user profile data (excludes password for security)
 */
public class UserProfileDTO {
    private Long id;
    private String username;
    private String displayName;
    private String role;
    private String confluencePat;
    private String customPersona;

    public UserProfileDTO() {}

    public UserProfileDTO(Long id, String username, String displayName, String role, 
                          String confluencePat, String customPersona) {
        this.id = id;
        this.username = username;
        this.displayName = displayName;
        this.role = role;
        this.confluencePat = confluencePat;
        this.customPersona = customPersona;
    }

    // Getters and Setters
    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getUsername() {
        return username;
    }

    public void setUsername(String username) {
        this.username = username;
    }

    public String getDisplayName() {
        return displayName;
    }

    public void setDisplayName(String displayName) {
        this.displayName = displayName;
    }

    public String getRole() {
        return role;
    }

    public void setRole(String role) {
        this.role = role;
    }

    public String getConfluencePat() {
        return confluencePat;
    }

    public void setConfluencePat(String confluencePat) {
        this.confluencePat = confluencePat;
    }

    public String getCustomPersona() {
        return customPersona;
    }

    public void setCustomPersona(String customPersona) {
        this.customPersona = customPersona;
    }
}
