package com.dogdaycare.controller;

import com.dogdaycare.model.GroomingAddOn;
import com.dogdaycare.model.GroomingPriceRange;
import com.dogdaycare.model.GroomingRequest;
import com.dogdaycare.model.GroomingRequestStatus;
import com.dogdaycare.repository.GroomingRequestRepository;
import com.dogdaycare.service.GroomingPricingService;
import com.dogdaycare.service.GroomingPricingService.GroomingEstimate;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/groomer/requests")
@PreAuthorize("hasAnyRole('GROOMER', 'ADMIN')")
public class GroomerEstimateController {

    private final GroomingRequestRepository requestRepository;

    private final GroomingPricingService pricingService;

    public GroomerEstimateController(
            GroomingRequestRepository requestRepository,
            GroomingPricingService pricingService
    ) {

        this.requestRepository = requestRepository;
        this.pricingService = pricingService;
    }

    // ==========================================
    // Preview adjusted grooming services
    // ==========================================

    @PostMapping(
            value = "/{requestId}/estimate",
            consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE
    )
    public ResponseEntity<?> previewEstimate(
            @PathVariable Long requestId,
            @RequestBody AdjustmentRequest form
    ) {

        GroomingRequest request = requestRepository
                .findById(requestId)
                .orElse(null);

        if (request == null) {

            return error(
                    HttpStatus.NOT_FOUND,
                    "Grooming request not found."
            );
        }

        // Service adjustments are available only
        // for requests awaiting approval.

        if (request.getStatus()
                != GroomingRequestStatus.PENDING) {

            return error(
                    HttpStatus.CONFLICT,
                    "Only pending grooming requests "
                            + "can be adjusted."
            );
        }

        if (form == null || form.addOns() == null) {

            return error(
                    HttpStatus.BAD_REQUEST,
                    "Please provide the selected services."
            );
        }

        if (form.addOns().size()
                > GroomingAddOn.values().length) {

            return error(
                    HttpStatus.BAD_REQUEST,
                    "Too many grooming services selected."
            );
        }

        List<GroomingAddOn> selectedAddOns =
                new ArrayList<>();

        try {

            for (String serviceCode : form.addOns()) {

                if (serviceCode == null) {

                    throw new IllegalArgumentException(
                            "Invalid grooming add-on."
                    );
                }

                selectedAddOns.add(
                        GroomingAddOn.valueOf(serviceCode)
                );
            }

        } catch (IllegalArgumentException exception) {

            return error(
                    HttpStatus.BAD_REQUEST,
                    "An invalid grooming service "
                            + "was selected."
            );
        }

        try {

            // The stored dog information determines
            // pricing. No prices or dog information
            // are accepted from the adjustment form.

            GroomingEstimate estimate =
                    pricingService.calculateEstimate(
                            request.getWeightRange(),
                            request.getCoatType(),
                            selectedAddOns
                    );

            return ResponseEntity.ok(
                    createEstimateResponse(estimate)
            );

        } catch (IllegalArgumentException exception) {

            return error(
                    HttpStatus.BAD_REQUEST,
                    exception.getMessage()
            );
        }
    }

    // ==========================================
    // Estimate response
    // ==========================================

    private EstimateResponse createEstimateResponse(
            GroomingEstimate estimate
    ) {

        List<EstimateItem> items = new ArrayList<>();

        // Base grooming is always included.

        items.add(
                new EstimateItem(
                        "BASE_GROOMING",
                        "Base Grooming",
                        estimate.basePrice()
                )
        );

        // Include the selected add-on services.

        estimate.addOnPrices().forEach(
                (addOn, price) -> items.add(
                        new EstimateItem(
                                addOn.name(),
                                addOn.getDisplayName(),
                                price
                        )
                )
        );

        return new EstimateResponse(
                List.copyOf(items),
                estimate.total()
        );
    }

    // ==========================================
    // Error responses
    // ==========================================

    private ResponseEntity<Map<String, String>> error(
            HttpStatus status,
            String message
    ) {

        return ResponseEntity
                .status(status)
                .body(Map.of("message", message));
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<Map<String, String>>
    handleInvalidRequest(
            HttpMessageNotReadableException exception
    ) {

        return error(
                HttpStatus.BAD_REQUEST,
                "Please provide valid grooming services."
        );
    }

    // ==========================================
    // Request and response structures
    // ==========================================

    public record AdjustmentRequest(
            List<String> addOns
    ) {
    }

    public record EstimateItem(
            String serviceCode,
            String serviceName,
            GroomingPriceRange price
    ) {
    }

    public record EstimateResponse(
            List<EstimateItem> items,
            GroomingPriceRange total
    ) {
    }
}