package com.dogdaycare.model;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.CreationTimestamp;

import java.time.Instant;
import java.time.LocalDate;

@Entity
@Table(name = "grooming_document")
@Getter
@Setter
public class GroomingDocument {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    // ==========================================
    // Document ownership
    // ==========================================

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "grooming_client_id", nullable = false)
    private GroomingClient groomingClient;

    // Optional request that supplied the document
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "grooming_request_id")
    private GroomingRequest groomingRequest;

    // ==========================================
    // File metadata
    // ==========================================

    @Column(name = "file_name", nullable = false, length = 255)
    private String fileName;

    @Column(
            name = "file_path",
            nullable = false,
            unique = true,
            length = 1024
    )
    private String filePath;

    @Column(name = "file_type", nullable = false, length = 255)
    private String fileType;

    @Column(name = "size_bytes", nullable = false)
    private Long sizeBytes;

    // ==========================================
    // Vaccine information
    // ==========================================

    @Column(name = "expiration_date", nullable = false)
    private LocalDate expirationDate;

    // ==========================================
    // Groomer or administrator verification
    // ==========================================

    @Column(name = "verified_at")
    private Instant verifiedAt;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "verified_by_user_id")
    private User verifiedBy;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;
}