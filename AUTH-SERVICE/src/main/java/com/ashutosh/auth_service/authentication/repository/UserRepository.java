package com.ashutosh.auth_service.authentication.repository;

import com.ashutosh.auth_service.authentication.entity.User;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface UserRepository extends JpaRepository<User, UUID> {

    Optional<User> findByEmail(String email);

    Optional<User> findByEmailIgnoreCase(String email);

    boolean existsByEmailIgnoreCase(String email);

    Optional<User> findByEmailIgnoreCaseAndIsActiveTrue(String email);

    Optional<User> findByIdAndIsActiveTrue(UUID id);

    @Query("SELECT u.id FROM User u WHERE LOWER(u.email) = LOWER(:email)")
    Optional<UUID> findIdByEmail(@Param("email") String email);

    @Query("""
            SELECT u FROM User u
            WHERE u.isActive = true
              AND (LOWER(u.name) LIKE LOWER(CONCAT('%', :query, '%')) ESCAPE '\\'
                OR LOWER(u.email) LIKE LOWER(CONCAT('%', :query, '%')) ESCAPE '\\')
            ORDER BY u.name ASC
            """)
    List<User> searchActiveUsers(@Param("query") String query, Pageable pageable);
}
