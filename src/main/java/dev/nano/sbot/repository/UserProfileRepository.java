package dev.nano.sbot.repository;

import dev.nano.sbot.entity.UserProfile;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

/**
 * Repository for user profile entity operations.
 * Provides user lookup and authentication support.
 * 
 * @author vvarakavi
 * @since 1.0
 */
@Repository
public interface UserProfileRepository extends JpaRepository<UserProfile, Long> {
    Optional<UserProfile> findByUsername(String username);
}
