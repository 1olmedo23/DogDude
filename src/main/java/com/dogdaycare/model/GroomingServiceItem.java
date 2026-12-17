package com.dogdaycare.model;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.CreationTimestamp;

import java.math.BigDecimal;
import java.time.Instant;

@Entity
@Table(
        name = "grooming_service_item",
        uniqueConstraints = {
                @UniqueConstraint(
                        name = "uk_grooming_service_item",
                        columnNames = {
                                "grooming_request_id",
                                "pricing_stage",
                                "service_code"
                        }
                )
        }
)
@Getter
@Setter
public class GroomingServiceItem {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "grooming_request_id", nullable = false)
    private GroomingRequest groomingRequest;

    @Column(name = "service_code", nullable = false, length = 50)
    private String serviceCode;

    @Column(name = "service_name", nullable = false, length = 255)
    private String serviceName;

    @Enumerated(EnumType.STRING)
    @Column(name = "pricing_stage", nullable = false, length = 20)
    private GroomingPricingStage pricingStage;

    @Column(
            name = "minimum_price",
            nullable = false,
            precision = 10,
            scale = 2
    )
    private BigDecimal minimumPrice;

    @Column(
            name = "maximum_price",
            nullable = false,
            precision = 10,
            scale = 2
    )
    private BigDecimal maximumPrice;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;
}