package dev.nano.sbot.dto;

/**
 * DTO for login response
 */
public class LoginResponse {
    private String token;
    private UserProfileDTO profile;
    private String message;

    public LoginResponse() {}

    public LoginResponse(String token, UserProfileDTO profile) {
        this.token = token;
        this.profile = profile;
        this.message = "Login successful";
    }

    public LoginResponse(String message) {
        this.message = message;
    }

    public String getToken() {
        return token;
    }

    public void setToken(String token) {
        this.token = token;
    }

    public UserProfileDTO getProfile() {
        return profile;
    }

    public void setProfile(UserProfileDTO profile) {
        this.profile = profile;
    }

    public String getMessage() {
        return message;
    }

    public void setMessage(String message) {
        this.message = message;
    }
}
