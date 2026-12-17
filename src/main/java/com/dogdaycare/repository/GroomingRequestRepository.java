package com.dogdaycare.repository;

import com.dogdaycare.model.GroomingRequest;
import com.dogdaycare.model.GroomingRequestStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.List;

public interface GroomingRequestRepository
        extends JpaRepository<GroomingRequest, Long> {

    List<GroomingRequest>
    findByGroomingClientIdOrderByCreatedAtDesc(
            Long groomingClientId
    );

    List<GroomingRequest>
    findByStatusOrderByCreatedAtAsc(
            GroomingRequestStatus status
    );

    List<GroomingRequest>
    findByStatusOrderByCreatedAtDesc(
            GroomingRequestStatus status
    );

    List<GroomingRequest>
    findByStatusOrderByAppointmentDateAscAppointmentTimeAsc(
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
}