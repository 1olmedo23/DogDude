package com.dogdaycare.repository;

import com.dogdaycare.model.EvaluationRequest;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface EvaluationRepository
        extends JpaRepository<EvaluationRequest, Long> {

    Optional<EvaluationRequest> findByEmail(String email);

    // Use the most recent evaluation for a given email.
    // Existing name/dog display functionality.
    Optional<EvaluationRequest>
    findTopByEmailOrderByCreatedAtDesc(String email);

    // Grooming customer identification.
    @Query("""
            SELECT e
            FROM EvaluationRequest e
            WHERE e.approved = true
              AND LOWER(TRIM(e.email)) = LOWER(TRIM(:email))
            """)
    List<EvaluationRequest> findApprovedByNormalizedEmail(
            @Param("email") String email
    );
}