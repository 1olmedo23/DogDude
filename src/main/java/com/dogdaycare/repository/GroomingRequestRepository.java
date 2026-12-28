package com.dogdaycare.repository;

import com.dogdaycare.model.GroomingRequest;
import com.dogdaycare.model.GroomingRequestStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.EntityGraph;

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
}