package com.dogdaycare.repository;

import com.dogdaycare.model.GroomingDocument;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.List;

public interface GroomingDocumentRepository
        extends JpaRepository<GroomingDocument, Long> {

    List<GroomingDocument>
    findByGroomingClientIdOrderByCreatedAtDesc(
            Long groomingClientId
    );

    List<GroomingDocument>
    findByGroomingRequestIdOrderByCreatedAtDesc(
            Long groomingRequestId
    );

    List<GroomingDocument>
    findByGroomingClientIdAndExpirationDateGreaterThanEqualOrderByExpirationDateDesc(
            Long groomingClientId,
            LocalDate date
    );

    List<GroomingDocument>
    findByGroomingClientIdAndExpirationDateBeforeOrderByExpirationDateAsc(
            Long groomingClientId,
            LocalDate date
    );

    List<GroomingDocument>
    findByGroomingClientIdAndVerifiedAtIsNullOrderByCreatedAtDesc(
            Long groomingClientId
    );
}