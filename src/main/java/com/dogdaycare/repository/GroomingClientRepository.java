package com.dogdaycare.repository;

import com.dogdaycare.model.GroomingClient;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.jpa.repository.EntityGraph;

import java.util.List;
import java.util.Optional;

public interface GroomingClientRepository
        extends JpaRepository<GroomingClient, Long> {

    Optional<GroomingClient> findByUserId(Long userId);

    @Query("""
            SELECT gc
            FROM GroomingClient gc
            WHERE LOWER(TRIM(gc.email)) = LOWER(TRIM(:email))
              AND LOWER(TRIM(gc.fullName)) = LOWER(TRIM(:fullName))
            """)
    List<GroomingClient> findMatchingClients(
            @Param("email") String email,
            @Param("fullName") String fullName
    );

    @EntityGraph(attributePaths = "user")
    List<GroomingClient> findAllByOrderByFullNameAsc();
}