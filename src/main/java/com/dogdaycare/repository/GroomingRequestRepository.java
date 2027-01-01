package com.dogdaycare.repository;

import com.dogdaycare.model.GroomingRequest;
import com.dogdaycare.model.GroomingRequestStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.EntityGraph;
import com.dogdaycare.model.GroomingWeightRange;
import com.dogdaycare.model.GroomingCoatType;

import java.time.Instant;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

import java.time.LocalDate;
import java.util.List;

public interface GroomingRequestRepository
        extends JpaRepository<GroomingRequest, Long> {

    List<GroomingRequest>
    findByGroomingClientIdOrderByCreatedAtDesc(
            Long groomingClientId
    );

    @EntityGraph(attributePaths = "groomingClient")
    List<GroomingRequest>
    findByStatusOrderByCreatedAtAsc(
            GroomingRequestStatus status
    );

    @EntityGraph(attributePaths = "groomingClient")
    List<GroomingRequest>
    findByStatusOrderByAppointmentDateAscAppointmentTimeAsc(
            GroomingRequestStatus status
    );

    List<GroomingRequest>
    findByStatusOrderByCreatedAtDesc(
            GroomingRequestStatus status
    );

    List<GroomingRequest>
    findByStatusAndAppointmentDateOrderByAppointmentTimeAsc(
            GroomingRequestStatus status,
            LocalDate appointmentDate
    );

    boolean existsByGroomingClientIdAndDogNameIgnoreCase(
            Long groomingClientId,
            String dogName
    );

    long countByStatus(GroomingRequestStatus status);

    long countByStatusAndAppointmentDateGreaterThanEqual(
            GroomingRequestStatus status,
            LocalDate appointmentDate
    );

    // Lock a request while processing an approval
// or another lifecycle modification.

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
        SELECT request
        FROM GroomingRequest request
        WHERE request.id = :id
        """)
    Optional<GroomingRequest> findByIdForUpdate(
            @Param("id") Long id
    );

    // ==========================================
// Load grooming client request summaries
// ==========================================

    @Query("""
        SELECT request.groomingClient.id AS clientId,
               request.dogName AS dogName,
               request.weightRange AS weightRange,
               request.coatType AS coatType,
               request.muzzleRequired AS muzzleRequired,
               request.status AS status,
               request.createdAt AS createdAt
        FROM GroomingRequest request
        ORDER BY request.createdAt DESC, request.id DESC
        """)
    List<ClientRequestSummary> findClientRequestSummaries();

// ==========================================
// Client directory projection
// ==========================================

    interface ClientRequestSummary {

        Long getClientId();

        String getDogName();

        GroomingWeightRange getWeightRange();

        GroomingCoatType getCoatType();

        boolean getMuzzleRequired();

        GroomingRequestStatus getStatus();

        Instant getCreatedAt();
    }
}