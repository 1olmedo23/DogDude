package com.dogdaycare.controller;

import com.dogdaycare.service.GroomingAppointmentService;
import com.dogdaycare.service.GroomingAppointmentService.ApprovalResult;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import com.dogdaycare.service.GroomingAppointmentService.DenialResult;
import com.dogdaycare.service.GroomingAppointmentService.RescheduleResult;
import com.dogdaycare.service.GroomingAppointmentService.CancellationResult;
import com.dogdaycare.service.GroomingAppointmentService.CompletionOptions;
import com.dogdaycare.service.GroomingAppointmentService.CompletionResult;

import java.math.BigDecimal;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/groomer/requests")
@PreAuthorize("hasAnyRole('GROOMER', 'ADMIN')")
public class GroomerAppointmentController {

    private final GroomingAppointmentService appointmentService;

    public GroomerAppointmentController(
            GroomingAppointmentService appointmentService
    ) {

        this.appointmentService = appointmentService;
    }

    // ==========================================
    // Approve and schedule a grooming request
    // ==========================================

    @PostMapping(
            value = "/{requestId}/approve",
            consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE
    )
    public ResponseEntity<ApprovalResult> approveRequest(
            @PathVariable Long requestId,
            @RequestBody ApprovalRequest form
    ) {

        ApprovalResult result =
                appointmentService.approveRequest(
                        requestId,
                        form.appointmentDate(),
                        form.appointmentTime(),
                        form.addOns()
                );

        return ResponseEntity.ok(result);
    }

    // ==========================================
// Reschedule a grooming appointment
// ==========================================

    @PostMapping(
            value = "/{requestId}/reschedule",
            consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE
    )
    public ResponseEntity<RescheduleResult> rescheduleAppointment(
            @PathVariable Long requestId,
            @RequestBody AppointmentSlotRequest form
    ) {

        RescheduleResult result =
                appointmentService.rescheduleAppointment(
                        requestId,
                        form.appointmentDate(),
                        form.appointmentTime()
                );

        return ResponseEntity.ok(result);
    }

    // ==========================================
// Cancel a grooming appointment
// ==========================================

    @PostMapping(
            value = "/{requestId}/cancel",
            consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE
    )
    public ResponseEntity<CancellationResult> cancelAppointment(
            @PathVariable Long requestId,
            @RequestBody CancellationRequest form
    ) {

        CancellationResult result =
                appointmentService.cancelAppointment(
                        requestId,
                        form.reason()
                );

        return ResponseEntity.ok(result);
    }

    // ==========================================
// Deny a grooming request
// ==========================================

    @PostMapping(
            value = "/{requestId}/deny",
            consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE
    )
    public ResponseEntity<DenialResult> denyRequest(
            @PathVariable Long requestId,
            @RequestBody DenialRequest form
    ) {

        DenialResult result =
                appointmentService.denyRequest(
                        requestId,
                        form.reason()
                );

        return ResponseEntity.ok(result);
    }

    // ==========================================
// Check for overlapping appointments
// ==========================================

    @PostMapping(
            value = "/{requestId}/overlaps",
            consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE
    )
    public ResponseEntity<OverlapResponse> checkOverlaps(
            @PathVariable Long requestId,
            @RequestBody AppointmentSlotRequest form
    ) {

        List<String> dogNames =
                appointmentService.findOverlappingDogs(
                        requestId,
                        form.appointmentDate(),
                        form.appointmentTime()
                );

        return ResponseEntity.ok(
                new OverlapResponse(dogNames)
        );
    }

    // ==========================================
// Load appointment completion options
// ==========================================

    @PostMapping(
            value = "/{requestId}/completion-options",
            produces = MediaType.APPLICATION_JSON_VALUE
    )
    public ResponseEntity<CompletionOptions> completionOptions(
            @PathVariable Long requestId
    ) {

        return ResponseEntity.ok(
                appointmentService.loadCompletionOptions(
                        requestId
                )
        );
    }

// ==========================================
// Complete a grooming appointment
// ==========================================

    @PostMapping(
            value = "/{requestId}/complete",
            consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE
    )
    public ResponseEntity<CompletionResult> completeAppointment(
            @PathVariable Long requestId,
            @RequestBody CompletionRequest form
    ) {

        CompletionResult result =
                appointmentService.completeAppointment(
                        requestId,
                        form.addOns(),
                        form.finalPrices(),
                        form.completionNote()
                );

        return ResponseEntity.ok(result);
    }

    // ==========================================
    // Error responses
    // ==========================================

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<Map<String, String>>
    handleAppointmentError(
            ResponseStatusException exception
    ) {

        String message = exception.getReason() != null
                ? exception.getReason()
                : "Unable to process the grooming appointment.";

        return ResponseEntity
                .status(exception.getStatusCode())
                .body(Map.of("message", message));
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<Map<String, String>>
    handleInvalidRequest(
            HttpMessageNotReadableException exception
    ) {

        return ResponseEntity
                .status(HttpStatus.BAD_REQUEST)
                .body(Map.of(
                        "message",
                        "Please provide valid appointment information."
                ));
    }

    // ==========================================
    // Approval request
    // ==========================================

    public record ApprovalRequest(
            LocalDate appointmentDate,
            LocalTime appointmentTime,
            List<String> addOns
    ) {
    }

    public record AppointmentSlotRequest(
            LocalDate appointmentDate,
            LocalTime appointmentTime
    ) {
    }

    public record OverlapResponse(
            List<String> dogNames
    ) {
    }

    public record DenialRequest(
            String reason
    ) {
    }

    public record CancellationRequest(
            String reason
    ) {
    }

    public record CompletionRequest(
            List<String> addOns,
            Map<String, BigDecimal> finalPrices,
            String completionNote
    ) {
    }
}