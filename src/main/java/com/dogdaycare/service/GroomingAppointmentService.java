package com.dogdaycare.service;

import com.dogdaycare.model.*;
import com.dogdaycare.repository.GroomingRequestRepository;
import com.dogdaycare.repository.GroomingServiceItemRepository;
import com.dogdaycare.service.GroomingPricingService.GroomingEstimate;

import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import java.time.Instant;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;

@Service
@Transactional
@PreAuthorize("hasAnyRole('GROOMER', 'ADMIN')")
public class GroomingAppointmentService {

    private final GroomingRequestRepository requestRepository;

    private final GroomingServiceItemRepository serviceItemRepository;

    private final GroomingPricingService pricingService;

    private final Clock businessClock;

    public GroomingAppointmentService(
            GroomingRequestRepository requestRepository,
            GroomingServiceItemRepository serviceItemRepository,
            GroomingPricingService pricingService,
            Clock businessClock
    ) {

        this.requestRepository = requestRepository;
        this.serviceItemRepository = serviceItemRepository;
        this.pricingService = pricingService;
        this.businessClock = businessClock;
    }

    // ==========================================
    // Approve and schedule a grooming request
    // ==========================================

    public ApprovalResult approveRequest(
            Long requestId,
            LocalDate appointmentDate,
            LocalTime appointmentTime,
            List<String> addOnCodes
    ) {

        GroomingRequest request = requestRepository
                .findByIdForUpdate(requestId)
                .orElseThrow(() ->
                        new ResponseStatusException(
                                HttpStatus.NOT_FOUND,
                                "Grooming request not found."
                        )
                );

        // Only pending requests may be approved.

        if (request.getStatus()
                != GroomingRequestStatus.PENDING) {

            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "This grooming request is no longer pending."
            );
        }

        validateAppointment(
                appointmentDate,
                appointmentTime
        );

        // Ensure the original submitted estimate exists.

        if (!serviceItemRepository
                .existsByGroomingRequestIdAndPricingStage(
                        requestId,
                        GroomingPricingStage.ESTIMATED
                )) {

            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "The original grooming estimate is unavailable."
            );
        }

        // Prevent duplicate or inconsistent pricing records.

        if (serviceItemRepository
                .existsByGroomingRequestIdAndPricingStage(
                        requestId,
                        GroomingPricingStage.AGREED
                )
                || serviceItemRepository
                .existsByGroomingRequestIdAndPricingStage(
                        requestId,
                        GroomingPricingStage.FINAL
                )) {

            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Pricing has already been finalized "
                            + "for this request stage."
            );
        }

        List<GroomingAddOn> addOns =
                parseSelectedAddOns(addOnCodes);

        GroomingEstimate estimate;

        try {

            // Always calculate using the stored dog
            // information and official pricing rules.

            estimate = pricingService.calculateEstimate(
                    request.getWeightRange(),
                    request.getCoatType(),
                    addOns
            );

        } catch (IllegalArgumentException exception) {

            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    exception.getMessage()
            );
        }

        // Save agreed pricing separately from
        // the customer's original estimated pricing.

        List<GroomingServiceItem> agreedItems =
                createAgreedItems(request, estimate);

        serviceItemRepository.saveAll(agreedItems);

        // Schedule the appointment.

        request.setAppointmentDate(appointmentDate);

        request.setAppointmentTime(appointmentTime);

        request.setStatus(
                GroomingRequestStatus.SCHEDULED
        );

        requestRepository.save(request);

        return new ApprovalResult(
                request.getId(),
                request.getAppointmentDate(),
                request.getAppointmentTime(),
                request.getStatus(),
                estimate.total()
        );
    }

    // ==========================================
// Reschedule an existing grooming appointment
// ==========================================

    public RescheduleResult rescheduleAppointment(
            Long requestId,
            LocalDate appointmentDate,
            LocalTime appointmentTime
    ) {

        GroomingRequest request = requestRepository
                .findByIdForUpdate(requestId)
                .orElseThrow(() ->
                        new ResponseStatusException(
                                HttpStatus.NOT_FOUND,
                                "Grooming request not found."
                        )
                );

        // Only scheduled appointments can be rescheduled.

        if (request.getStatus()
                != GroomingRequestStatus.SCHEDULED) {

            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Only scheduled grooming appointments "
                            + "can be rescheduled."
            );
        }

        // Reuse the same appointment validation
        // used during initial approval.

        validateAppointment(
                appointmentDate,
                appointmentTime
        );

        // Update only the appointment date and time.
        // Preserve the status, customer information,
        // estimated pricing and agreed pricing.

        request.setAppointmentDate(appointmentDate);

        request.setAppointmentTime(appointmentTime);

        requestRepository.save(request);

        return new RescheduleResult(
                request.getId(),
                request.getAppointmentDate(),
                request.getAppointmentTime(),
                request.getStatus()
        );
    }

    // ==========================================
// Cancel a scheduled grooming appointment
// ==========================================

    public CancellationResult cancelAppointment(
            Long requestId,
            String reason
    ) {

        GroomingRequest request = requestRepository
                .findByIdForUpdate(requestId)
                .orElseThrow(() ->
                        new ResponseStatusException(
                                HttpStatus.NOT_FOUND,
                                "Grooming request not found."
                        )
                );

        // Only scheduled appointments can be canceled.

        if (request.getStatus()
                != GroomingRequestStatus.SCHEDULED) {

            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Only scheduled grooming appointments "
                            + "can be canceled."
            );
        }

        // Validate the cancellation reason.

        if (reason == null || reason.isBlank()) {

            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Please provide a reason for canceling "
                            + "the appointment."
            );
        }

        String cancellationReason = reason.strip();

        if (cancellationReason.length() > 500) {

            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "The cancellation reason cannot exceed "
                            + "500 characters."
            );
        }

        // Preserve the appointment date, time,
        // customer information and pricing records.

        request.setCancellationReason(cancellationReason);

        request.setCanceledAt(businessClock.instant());

        request.setStatus(
                GroomingRequestStatus.CANCELED
        );

        requestRepository.save(request);

        return new CancellationResult(
                request.getId(),
                request.getStatus(),
                request.getCancellationReason(),
                request.getCanceledAt()
        );
    }

    // ==========================================
// Load appointment completion options
// ==========================================

    @Transactional(readOnly = true)
    public CompletionOptions loadCompletionOptions(Long requestId) {

        GroomingRequest request = requestRepository
                .findById(requestId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Grooming request not found."
                ));

        return buildCompletionOptions(request);
    }

// ==========================================
// Complete a scheduled grooming appointment
// ==========================================

    public CompletionResult completeAppointment(
            Long requestId,
            List<String> addOnCodes,
            Map<String, BigDecimal> finalPrices,
            String completionNote
    ) {

        GroomingRequest request = requestRepository
                .findByIdForUpdate(requestId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Grooming request not found."
                ));

        CompletionOptions options =
                buildCompletionOptions(request);

        List<GroomingAddOn> selectedAddOns =
                parseSelectedAddOns(addOnCodes);

        // Reuse existing service selection validation,
        // including duplicate and conflicting nail services.

        try {

            pricingService.calculateEstimate(
                    request.getWeightRange(),
                    request.getCoatType(),
                    selectedAddOns
            );

        } catch (IllegalArgumentException exception) {

            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    exception.getMessage()
            );
        }

        Set<String> selectedCodes =
                new HashSet<>(addOnCodes);

        selectedCodes.add("BASE_GROOMING");

        List<CompletionOption> selectedOptions =
                options.items().stream()
                        .filter(item -> selectedCodes.contains(
                                item.serviceCode()
                        ))
                        .toList();

        // Only variable-price services require a
        // groomer-entered final price.

        Set<String> requiredPriceCodes = new HashSet<>();

        for (CompletionOption option : selectedOptions) {

            if (!option.price().isFixedPrice()) {

                requiredPriceCodes.add(
                        option.serviceCode()
                );
            }
        }

        if (finalPrices == null
                || !finalPrices.keySet().equals(
                requiredPriceCodes
        )) {

            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Provide final prices only for selected "
                            + "variable-price services."
            );
        }

        String note = completionNote == null
                ? null
                : completionNote.strip();

        if (note != null && note.length() > 500) {

            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Completion notes cannot exceed 500 characters."
            );
        }

        if (note != null && note.isBlank()) {
            note = null;
        }

        // Validate every price before saving any records.

        List<GroomingServiceItem> finalItems =
                new ArrayList<>();

        BigDecimal finalTotal = BigDecimal.ZERO;

        for (CompletionOption option : selectedOptions) {

            BigDecimal finalPrice =
                    resolveFinalPrice(option, finalPrices);

            GroomingServiceItem item =
                    new GroomingServiceItem();

            item.setGroomingRequest(request);
            item.setPricingStage(GroomingPricingStage.FINAL);

            item.setServiceCode(option.serviceCode());
            item.setServiceName(option.serviceName());

            item.setMinimumPrice(finalPrice);
            item.setMaximumPrice(finalPrice);

            finalItems.add(item);

            finalTotal = finalTotal.add(finalPrice);
        }

        // Preserve the original ESTIMATED and AGREED
        // pricing records.

        serviceItemRepository.saveAll(finalItems);

        request.setCompletionNote(note);
        request.setCompletedAt(businessClock.instant());

        request.setStatus(
                GroomingRequestStatus.COMPLETED
        );

        requestRepository.save(request);

        return new CompletionResult(
                request.getId(),
                request.getStatus(),
                finalTotal,
                request.getCompletedAt()
        );
    }

    // ==========================================
// Deny a pending grooming request
// ==========================================

    public DenialResult denyRequest(
            Long requestId,
            String reason
    ) {

        GroomingRequest request = requestRepository
                .findByIdForUpdate(requestId)
                .orElseThrow(() ->
                        new ResponseStatusException(
                                HttpStatus.NOT_FOUND,
                                "Grooming request not found."
                        )
                );

        // Only pending requests can be denied.

        if (request.getStatus()
                != GroomingRequestStatus.PENDING) {

            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Only pending grooming requests can be denied."
            );
        }

        if (reason == null || reason.isBlank()) {

            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Please provide a reason for denying the request."
            );
        }

        String denialReason = reason.strip();

        if (denialReason.length() > 500) {

            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "The denial reason cannot exceed 500 characters."
            );
        }

        // Preserve the original request and estimated services.

        request.setDenialReason(denialReason);

        request.setStatus(
                GroomingRequestStatus.DENIED
        );

        requestRepository.save(request);

        return new DenialResult(
                request.getId(),
                request.getStatus(),
                request.getDenialReason()
        );
    }

    // ==========================================
// Find appointments scheduled at the same time
// ==========================================

    @Transactional(readOnly = true)
    public List<String> findOverlappingDogs(
            Long requestId,
            LocalDate appointmentDate,
            LocalTime appointmentTime
    ) {

        GroomingRequest request = requestRepository
                .findById(requestId)
                .orElseThrow(() ->
                        new ResponseStatusException(
                                HttpStatus.NOT_FOUND,
                                "Grooming request not found."
                        )
                );

        // Support initial scheduling and future rescheduling.

        if (request.getStatus()
                != GroomingRequestStatus.PENDING
                && request.getStatus()
                != GroomingRequestStatus.SCHEDULED) {

            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "This grooming request cannot be scheduled."
            );
        }

        validateAppointment(
                appointmentDate,
                appointmentTime
        );

        return requestRepository
                .findByStatusAndAppointmentDateOrderByAppointmentTimeAsc(
                        GroomingRequestStatus.SCHEDULED,
                        appointmentDate
                )
                .stream()

                // Exclude the appointment being rescheduled.

                .filter(existing ->
                        !existing.getId().equals(requestId)
                )

                // Check the exact appointment time.

                .filter(existing ->
                        appointmentTime.equals(
                                existing.getAppointmentTime()
                        )
                )

                .map(GroomingRequest::getDogName)

                .sorted(String.CASE_INSENSITIVE_ORDER)

                .toList();
    }

    // ==========================================
    // Validate appointment date and time
    // ==========================================

    private void validateAppointment(
            LocalDate date,
            LocalTime time
    ) {

        if (date == null || time == null) {

            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Please select an appointment date and time."
            );
        }

        // Appointments use minute-level precision.

        if (time.getSecond() != 0 || time.getNano() != 0) {

            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Please select a valid appointment time."
            );
        }

        LocalDateTime appointment =
                LocalDateTime.of(date, time);

        // Reject nonexistent or ambiguous local times
        // during daylight-saving transitions.

        if (businessClock.getZone()
                .getRules()
                .getValidOffsets(appointment)
                .size() != 1) {

            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Please select an unambiguous local "
                            + "appointment time."
            );
        }

        if (!appointment.isAfter(
                LocalDateTime.now(businessClock)
        )) {

            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "The appointment must be scheduled "
                            + "for a future date and time."
            );
        }

        // No appointment capacity restriction.
        // Multiple appointments at the same time are allowed.
    }

    // ==========================================
    // Validate and convert selected add-ons
    // ==========================================

    private List<GroomingAddOn> parseSelectedAddOns(
            List<String> addOnCodes
    ) {

        if (addOnCodes == null) {

            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Please provide the selected services."
            );
        }

        if (addOnCodes.size()
                > GroomingAddOn.values().length) {

            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Too many grooming services selected."
            );
        }

        List<GroomingAddOn> selectedAddOns =
                new ArrayList<>();

        try {

            for (String code : addOnCodes) {

                if (code == null) {

                    throw new IllegalArgumentException(
                            "Invalid grooming add-on."
                    );
                }

                selectedAddOns.add(
                        GroomingAddOn.valueOf(code)
                );
            }

        } catch (IllegalArgumentException exception) {

            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "An invalid grooming service was selected."
            );
        }

        return selectedAddOns;
    }

    // ==========================================
    // Create agreed service pricing records
    // ==========================================

    private List<GroomingServiceItem> createAgreedItems(
            GroomingRequest request,
            GroomingEstimate estimate
    ) {

        List<GroomingServiceItem> items =
                new ArrayList<>();

        // Base Grooming is always included.

        items.add(
                createAgreedItem(
                        request,
                        "BASE_GROOMING",
                        "Base Grooming",
                        estimate.basePrice()
                )
        );

        estimate.addOnPrices().forEach(
                (addOn, price) -> items.add(
                        createAgreedItem(
                                request,
                                addOn.name(),
                                addOn.getDisplayName(),
                                price
                        )
                )
        );

        return items;
    }

    private GroomingServiceItem createAgreedItem(
            GroomingRequest request,
            String serviceCode,
            String serviceName,
            GroomingPriceRange price
    ) {

        GroomingServiceItem item =
                new GroomingServiceItem();

        item.setGroomingRequest(request);

        item.setPricingStage(
                GroomingPricingStage.AGREED
        );

        item.setServiceCode(serviceCode);

        item.setServiceName(serviceName);

        item.setMinimumPrice(price.minimum());

        item.setMaximumPrice(price.maximum());

        return item;
    }

    // ==========================================
// Build completion service options
// ==========================================

    private CompletionOptions buildCompletionOptions(
            GroomingRequest request
    ) {

        if (request.getStatus()
                != GroomingRequestStatus.SCHEDULED) {

            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Only scheduled grooming appointments "
                            + "can be completed."
            );
        }

        if (serviceItemRepository
                .existsByGroomingRequestIdAndPricingStage(
                        request.getId(),
                        GroomingPricingStage.FINAL
                )) {

            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Final grooming pricing already exists."
            );
        }

        List<GroomingServiceItem> agreedItems =
                serviceItemRepository
                        .findByGroomingRequestIdAndPricingStageOrderByIdAsc(
                                request.getId(),
                                GroomingPricingStage.AGREED
                        );

        Map<String, GroomingServiceItem> agreedByCode =
                new LinkedHashMap<>();

        for (GroomingServiceItem item : agreedItems) {

            agreedByCode.put(
                    item.getServiceCode(),
                    item
            );
        }

        GroomingServiceItem baseItem =
                agreedByCode.remove("BASE_GROOMING");

        if (baseItem == null) {

            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Agreed grooming pricing is unavailable."
            );
        }

        List<CompletionOption> options = new ArrayList<>();

        // Base grooming cannot be removed.

        options.add(createAgreedCompletionOption(baseItem));

        // Existing services retain their agreed prices.
        // Newly selected services use current pricing.

        for (GroomingAddOn addOn : GroomingAddOn.values()) {

            GroomingServiceItem agreedItem =
                    agreedByCode.remove(addOn.name());

            if (agreedItem != null) {

                options.add(
                        createAgreedCompletionOption(
                                agreedItem
                        )
                );

            } else {

                GroomingEstimate estimate =
                        pricingService.calculateEstimate(
                                request.getWeightRange(),
                                request.getCoatType(),
                                List.of(addOn)
                        );

                options.add(new CompletionOption(
                        addOn.name(),
                        addOn.getDisplayName(),
                        estimate.addOnPrices().get(addOn),
                        false
                ));
            }
        }

        if (!agreedByCode.isEmpty()) {

            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "An agreed grooming service is no longer recognized."
            );
        }

        return new CompletionOptions(
                List.copyOf(options)
        );
    }

// ==========================================
// Preserve previously agreed service pricing
// ==========================================

    private CompletionOption createAgreedCompletionOption(
            GroomingServiceItem item
    ) {

        return new CompletionOption(
                item.getServiceCode(),
                item.getServiceName(),
                new GroomingPriceRange(
                        item.getMinimumPrice(),
                        item.getMaximumPrice()
                ),
                true
        );
    }

// ==========================================
// Resolve and validate exact final prices
// ==========================================

    private BigDecimal resolveFinalPrice(
            CompletionOption option,
            Map<String, BigDecimal> finalPrices
    ) {

        GroomingPriceRange range = option.price();

        // Fixed prices are determined by the server.

        if (range.isFixedPrice()) {

            return range.minimum();
        }

        BigDecimal price =
                finalPrices.get(option.serviceCode());

        if (price == null
                || price.compareTo(range.minimum()) < 0
                || price.compareTo(range.maximum()) > 0) {

            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "The final price for "
                            + option.serviceName()
                            + " must be between $"
                            + range.minimum().toPlainString()
                            + " and $"
                            + range.maximum().toPlainString()
                            + "."
            );
        }

        try {

            // Variable-price services must be
            // finalized using whole-dollar amounts.

            return price.setScale(
                    0,
                    RoundingMode.UNNECESSARY
            ).setScale(2);

        } catch (ArithmeticException exception) {

            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Final prices must be whole-dollar amounts."
            );
        }
    }

    // ==========================================
    // Appointment approval result
    // ==========================================

    public record ApprovalResult(
            Long requestId,
            LocalDate appointmentDate,
            LocalTime appointmentTime,
            GroomingRequestStatus status,
            GroomingPriceRange agreedTotal
    ) {
    }

    public record DenialResult(
            Long requestId,
            GroomingRequestStatus status,
            String denialReason
    ) {
    }

    public record RescheduleResult(
            Long requestId,
            LocalDate appointmentDate,
            LocalTime appointmentTime,
            GroomingRequestStatus status
    ) {
    }

    public record CancellationResult(
            Long requestId,
            GroomingRequestStatus status,
            String cancellationReason,
            Instant canceledAt
    ) {
    }

    // ==========================================
// Completion service options
// ==========================================

    public record CompletionOption(
            String serviceCode,
            String serviceName,
            GroomingPriceRange price,
            boolean agreed
    ) {
    }

    public record CompletionOptions(
            List<CompletionOption> items
    ) {
    }

// ==========================================
// Appointment completion result
// ==========================================

    public record CompletionResult(
            Long requestId,
            GroomingRequestStatus status,
            BigDecimal finalTotal,
            Instant completedAt
    ) {
    }
}