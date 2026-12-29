package com.dogdaycare.model;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;

@Entity
@Table(
        name = "grooming_request",
        uniqueConstraints = {
                @UniqueConstraint(
                        name = "uk_grooming_request_client",
                        columnNames = {
                                "id",
                                "grooming_client_id"
                        }
                )
        }
)
@Getter
@Setter
public class GroomingRequest {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    // ==========================================
    // Grooming client
    // ==========================================

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "grooming_client_id", nullable = false)
    private GroomingClient groomingClient;

    // ==========================================
    // Contact information at submission
    // ==========================================

    @Column(name = "client_name", nullable = false, length = 255)
    private String clientName;

    @Column(name = "client_email", nullable = false, length = 255)
    private String clientEmail;

    @Column(name = "client_phone", nullable = false, length = 30)
    private String clientPhone;

    // ==========================================
    // Dog information
    // ==========================================

    @Column(name = "dog_name", nullable = false, length = 255)
    private String dogName;

    @Enumerated(EnumType.STRING)
    @Column(name = "weight_range", nullable = false, length = 30)
    private GroomingWeightRange weightRange;

    @Enumerated(EnumType.STRING)
    @Column(name = "coat_type", nullable = false, length = 30)
    private GroomingCoatType coatType;

    @Column(name = "muzzle_required", nullable = false)
    private boolean muzzleRequired = false;

    @Column(name = "customer_note", length = 250)
    private String customerNote;

    // ==========================================
    // Request lifecycle
    // ==========================================

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 30)
    private GroomingRequestStatus status =
            GroomingRequestStatus.PENDING;

    // ==========================================
    // Appointment information
    // ==========================================

    @Column(name = "appointment_date")
    private LocalDate appointmentDate;

    @Column(name = "appointment_time")
    private LocalTime appointmentTime;

    // ==========================================
    // Customer-facing messages
    // ==========================================

    @Column(name = "denial_reason", columnDefinition = "TEXT")
    private String denialReason;

    @Column(name = "completion_note", columnDefinition = "TEXT")
    private String completionNote;

    @Column(name = "cancellation_reason", columnDefinition = "TEXT")
    private String cancellationReason;

    // ==========================================
    // Audit timestamps
    // ==========================================

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Column(name = "completed_at")
    private Instant completedAt;

    @Column(name = "canceled_at")
    private Instant canceledAt;
}