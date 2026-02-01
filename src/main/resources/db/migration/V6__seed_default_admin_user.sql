-- V6: Seed default admin user
-- Password is BCrypt hash of 'admin' - CHANGE IN PRODUCTION!

INSERT INTO user_profile (username, password, display_name, role, confluence_pat, custom_persona, created_at, updated_at) 
VALUES (
    'admin', 
    '',
    'Guest', 
    'Backend Engineer',
    '',
    '',
    CURRENT_TIMESTAMP,
    CURRENT_TIMESTAMP
) ON CONFLICT (username) DO NOTHING;
