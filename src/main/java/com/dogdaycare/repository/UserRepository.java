package com.dogdaycare.repository;

import com.dogdaycare.model.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface UserRepository extends JpaRepository<User, Long> {

    Optional<User> findByUsername(String username);

    // Grooming customer identification.
    @Query("""
            SELECT u
            FROM User u
            WHERE LOWER(TRIM(u.username)) = LOWER(TRIM(:username))
            """)
    List<User> findByNormalizedUsername(
            @Param("username") String username
    );
}