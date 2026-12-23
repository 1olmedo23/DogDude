package com.dogdaycare.controller;

import com.dogdaycare.dto.GroomingEstimateRequest;
import com.dogdaycare.dto.GroomingRequestForm;
import com.dogdaycare.model.GroomingPriceRange;
import com.dogdaycare.service.GroomingPricingService;
import com.dogdaycare.service.GroomingPricingService.GroomingEstimate;
import com.dogdaycare.service.GroomingRequestService;
import com.dogdaycare.service.GroomingRequestService.SubmissionResult;

import jakarta.validation.Valid;
import jakarta.validation.ConstraintViolationException;

import org.apache.catalina.connector.ClientAbortException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.WebDataBinder;
import org.springframework.web.bind.annotation.*;
import com.dogdaycare.service.GroomingCustomerIdentificationService;
import com.dogdaycare.service.GroomingVaccineEligibilityService;
import com.dogdaycare.service.GroomingDocumentService.InvalidDocumentException;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/grooming")
public class GroomingRequestController {

    private static final Logger log =
            LoggerFactory.getLogger(
                    GroomingRequestController.class
            );

    private final GroomingPricingService pricingService;

    private final GroomingRequestService requestService;

    private final GroomingCustomerIdentificationService
            identificationService;

    private final GroomingVaccineEligibilityService
            vaccineEligibilityService;

    public GroomingRequestController(
            GroomingPricingService pricingService,
            GroomingRequestService requestService,
            GroomingCustomerIdentificationService identificationService,
            GroomingVaccineEligibilityService vaccineEligibilityService
    ) {

        this.pricingService = pricingService;
        this.requestService = requestService;
        this.identificationService = identificationService;
        this.vaccineEligibilityService = vaccineEligibilityService;
    }

    // ==========================================
    // Restrict multipart form binding
    // ==========================================

    @InitBinder("groomingRequestForm")
    public void configureRequestBinding(
            WebDataBinder binder
    ) {

        binder.setAllowedFields(
                "clientName",
                "clientEmail",
                "clientPhone",
                "dogName",
                "weightRange",
                "coatType",
                "addOns",
                "addOns[*]",
                "muzzleRequired",
                "customerNote",
                "vaccineRecord",
                "vaccineExpirationDate"
        );
    }

    // ==========================================
    // Calculate grooming estimate
    // ==========================================

    @PostMapping(
            value = "/estimate",
            consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE
    )
    public ResponseEntity<?> calculateEstimate(
            @Valid @RequestBody GroomingEstimateRequest form,
            BindingResult bindingResult
    ) {

        if (bindingResult.hasErrors()) {

            return validationError(bindingResult);
        }

        try {

            GroomingEstimate estimate =
                    pricingService.calculateEstimate(
                            form.getWeightRange(),
                            form.getCoatType(),
                            form.getAddOns()
                    );

            return ResponseEntity.ok(
                    createEstimateResponse(estimate)
            );

        } catch (IllegalArgumentException exception) {

            return badRequest(
                    "Please check your weight range, "
                            + "coat type, and selected services. "
                            + "Only one nail service may be selected."
            );
        }
    }

    // ==========================================
// Check vaccine upload requirements
// ==========================================

    @PostMapping(
            value = "/vaccine-requirement",
            consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE
    )
    public ResponseEntity<?> checkVaccineRequirement(
            @Valid @RequestBody GroomingRequestForm form,
            BindingResult bindingResult,
            Authentication authentication
    ) {

        if (bindingResult.hasErrors()) {

            return validationError(bindingResult);
        }

        try {

            GroomingCustomerIdentificationService.CustomerMatch match;

            if (isAuthenticatedCustomer(authentication)) {

                match = identificationService
                        .identifyAuthenticatedCustomer(
                                authentication.getName(),
                                form
                        );

            } else {

                match = identificationService
                        .identifyPublicCustomer(form);
            }

            boolean uploadRequired =
                    vaccineEligibilityService
                            .requiresNewUpload(match);

            return ResponseEntity.ok(
                    new VaccineRequirementResponse(
                            uploadRequired
                    )
            );

        } catch (IllegalArgumentException exception) {

            return badRequest(
                    "Please check your customer and dog information."
            );
        }
    }

    // ==========================================
    // Submit grooming request
    // ==========================================

    @PostMapping(
            value = "/requests",
            consumes = MediaType.MULTIPART_FORM_DATA_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE
    )
    public ResponseEntity<?> submitRequest(
            @Valid
            @ModelAttribute("groomingRequestForm")
            GroomingRequestForm form,

            BindingResult bindingResult,

            Authentication authentication
    ) throws IOException {

        // Reject unexpected submitted fields.

        if (bindingResult.getSuppressedFields().length > 0) {

            return badRequest(
                    "The grooming request contains "
                            + "unsupported information."
            );
        }

        if (bindingResult.hasErrors()) {

            return validationError(bindingResult);
        }

        try {

            SubmissionResult result;

            // Only authenticated CUSTOMER accounts
            // receive authenticated customer treatment.

            if (isAuthenticatedCustomer(authentication)) {

                result =
                        requestService.submitAuthenticatedRequest(
                                authentication.getName(),
                                form
                        );

            } else {

                result =
                        requestService.submitPublicRequest(form);
            }

            // Return only the information needed for
            // the customer's confirmation screen.

            SubmissionResponse response =
                    new SubmissionResponse(
                            "Your grooming request has been received. "
                                    + "Please wait for a text or call "
                                    + "from our groomer.",
                            createEstimateResponse(
                                    result.estimate()
                            )
                    );

            return ResponseEntity
                    .status(HttpStatus.CREATED)
                    .body(response);

        } catch (InvalidDocumentException exception) {

            return badRequest(
                    "The file you uploaded could not be accepted. "
                            + "Please return to the vaccine record step "
                            + "and upload a valid PDF, JPEG, PNG, HEIC or HEIF file."
            );

        } catch (IllegalArgumentException exception) {

            return badRequest(
                    "Please check your grooming request information. "
                            + "If a current vaccine record is required, "
                            + "please upload the record and include "
                            + "its expiration date."
            );
        }
    }

    // ==========================================
    // Identify authenticated customers
    // ==========================================

    private boolean isAuthenticatedCustomer(
            Authentication authentication
    ) {

        if (authentication == null
                || !authentication.isAuthenticated()) {

            return false;
        }

        return authentication.getAuthorities()
                .stream()
                .anyMatch(authority ->
                        "ROLE_CUSTOMER".equals(
                                authority.getAuthority()
                        )
                );
    }

    // ==========================================
    // Convert estimate to customer-facing response
    // ==========================================

    private EstimateResponse createEstimateResponse(
            GroomingEstimate estimate
    ) {

        List<EstimateItem> items = new ArrayList<>();

        // Base grooming is mandatory.

        items.add(
                new EstimateItem(
                        "BASE_GROOMING",
                        "Base Grooming",
                        estimate.basePrice()
                )
        );

        // Include selected add-ons.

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
    // Validation error responses
    // ==========================================

    private ResponseEntity<ErrorResponse> validationError(
            BindingResult bindingResult
    ) {

        Map<String, String> fieldErrors =
                new LinkedHashMap<>();

        bindingResult.getFieldErrors()
                .forEach(error -> {

                    String message =
                            error.isBindingFailure()
                                    ? "Please enter a valid value."
                                    : error.getDefaultMessage();

                    fieldErrors.putIfAbsent(
                            error.getField(),
                            message != null
                                    ? message
                                    : "Please check this field."
                    );
                });

        return ResponseEntity
                .badRequest()
                .body(
                        new ErrorResponse(
                                "Please correct the highlighted information.",
                                fieldErrors
                        )
                );
    }

    private ResponseEntity<ErrorResponse> badRequest(
            String message
    ) {

        return ResponseEntity
                .badRequest()
                .body(
                        new ErrorResponse(
                                message,
                                Map.of()
                        )
                );
    }

    // ==========================================
    // Controller-specific exception handling
    // ==========================================

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ErrorResponse> handleInvalidJson(
            HttpMessageNotReadableException exception
    ) {

        return badRequest(
                "Please provide valid grooming selections."
        );
    }

    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<ErrorResponse> handleConstraintViolation(
            ConstraintViolationException exception
    ) {

        return badRequest(
                "Please check the required grooming request information."
        );
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<ErrorResponse> handleAccessDenied(
            AccessDeniedException exception
    ) {

        return ResponseEntity
                .status(HttpStatus.FORBIDDEN)
                .body(
                        new ErrorResponse(
                                "You do not have permission "
                                        + "to perform this action.",
                                Map.of()
                        )
                );
    }

    @ExceptionHandler(ClientAbortException.class)
    public void handleClientAbort(
            ClientAbortException exception
    ) {

        // The client disconnected.
        // Do not attempt to send another response.
    }

    @ExceptionHandler(IOException.class)
    public ResponseEntity<ErrorResponse> handleStorageFailure(
            IOException exception
    ) {

        log.error(
                "Unable to process grooming document.",
                exception
        );

        return ResponseEntity
                .status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(
                        new ErrorResponse(
                                "We could not process your request. "
                                        + "Please try again.",
                                Map.of()
                        )
                );
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ErrorResponse> handleUnexpectedFailure(
            Exception exception
    ) {

        log.error(
                "Unexpected grooming request error.",
                exception
        );

        return ResponseEntity
                .status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(
                        new ErrorResponse(
                                "We could not process your request. "
                                        + "Please try again.",
                                Map.of()
                        )
                );
    }

    // ==========================================
    // Customer-facing response structures
    // ==========================================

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

    public record SubmissionResponse(
            String message,
            EstimateResponse estimate
    ) {
    }

    public record ErrorResponse(
            String message,
            Map<String, String> fieldErrors
    ) {
    }

    public record VaccineRequirementResponse(
            boolean uploadRequired
    ) {
    }
}