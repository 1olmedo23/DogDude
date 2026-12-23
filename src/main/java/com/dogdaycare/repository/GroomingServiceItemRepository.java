package com.dogdaycare.repository;

import com.dogdaycare.model.GroomingPricingStage;
import com.dogdaycare.model.GroomingServiceItem;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface GroomingServiceItemRepository
        extends JpaRepository<GroomingServiceItem, Long> {

    List<GroomingServiceItem>
    findByGroomingRequestIdAndPricingStageOrderByIdAsc(
            Long groomingRequestId,
            GroomingPricingStage pricingStage
    );

    List<GroomingServiceItem>
    findByGroomingRequestIdOrderByIdAsc(
            Long groomingRequestId
    );

    boolean existsByGroomingRequestIdAndPricingStage(
            Long groomingRequestId,
            GroomingPricingStage pricingStage
    );

    List<GroomingServiceItem>
    findByGroomingRequestIdInAndPricingStageOrderByIdAsc(
            List<Long> groomingRequestIds,
            GroomingPricingStage pricingStage
    );
}