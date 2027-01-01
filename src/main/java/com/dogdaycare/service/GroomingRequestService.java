package com.dogdaycare.service;

import com.dogdaycare.dto.GroomingRequestForm;
import com.dogdaycare.model.GroomingAddOn;
import com.dogdaycare.model.GroomingClient;
import com.dogdaycare.model.GroomingDocument;
import com.dogdaycare.model.GroomingPriceRange;
import com.dogdaycare.model.GroomingPricingStage;
import com.dogdaycare.model.GroomingRequest;
import com.dogdaycare.model.GroomingRequestStatus;
import com.dogdaycare.model.GroomingServiceItem;
import com.dogdaycare.model.User;

import com.dogdaycare.repository.GroomingClientRepository;
import com.dogdaycare.repository.GroomingDocumentRepository;
import com.dogdaycare.repository.GroomingRequestRepository;
import com.dogdaycare.repository.GroomingServiceItemRepository;
import com.dogdaycare.repository.UserRepository;

import com.dogdaycare.service
        .GroomingCustomerIdentificationService.CustomerMatch;
import com.dogdaycare.service
        .GroomingCustomerIdentificationService.MatchType;
import com.dogdaycare.service
        .GroomingDocumentService.StoredDocument;
import com.dogdaycare.service
        .GroomingPricingService.GroomingEstimate;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Validator;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

@Service
@Transactional(rollbackFor = IOException.class)
public class GroomingRequestService {

    private static final Logger log =
            LoggerFactory.getLogger(
                    GroomingRequestService.class
            );

    private final GroomingCustomerIdentificationService
            identificationService;

    private final GroomingVaccineEligibilityService
            vaccineEligibilityService;

    private final GroomingPricingService pricingService;

    private final GroomingDocumentService documentService;

    private final GroomingClientRepository clientRepository;

    private final GroomingRequestRepository requestRepository;

    private final GroomingServiceItemRepository
            serviceItemRepository;

    private final GroomingDocumentRepository
            documentRepository;

    private final UserRepository userRepository;

    private final Validator validator;

    private final GroomingNotificationService notificationService;

    public GroomingRequestService(
            GroomingCustomerIdentificationService identificationService,
            GroomingVaccineEligibilityService vaccineEligibilityService,
            GroomingPricingService pricingService,
            GroomingDocumentService documentService,
            GroomingClientRepository clientRepository,
            GroomingRequestRepository requestRepository,
            GroomingServiceItemRepository serviceItemRepository,
            GroomingDocumentRepository documentRepository,
            UserRepository userRepository,
            Validator validator,
            GroomingNotificationService notificationService
    ) {

        this.identificationService = identificationService;
        this.vaccineEligibilityService = vaccineEligibilityService;
        this.pricingService = pricingService;
        this.documentService = documentService;
        this.clientRepository = clientRepository;
        this.requestRepository = requestRepository;
        this.serviceItemRepository = serviceItemRepository;
        this.documentRepository = documentRepository;
        this.userRepository = userRepository;
        this.validator = validator;
        this.notificationService = notificationService;
    }

    // --------------------------------------------------
    // Internal submission result.
    // --------------------------------------------------

    public record SubmissionResult(
            Long requestId,
            GroomingEstimate estimate
    ) {
    }

    // --------------------------------------------------
    // Submit a public grooming request.
    // --------------------------------------------------

    public SubmissionResult submitPublicRequest(
            GroomingRequestForm form
    ) throws IOException {

        validateForm(form);

        CustomerMatch customerMatch =
                identificationService
                        .identifyPublicCustomer(form);

        return submitRequest(
                form,
                customerMatch
        );
    }

    // --------------------------------------------------
    // Submit an authenticated customer grooming request.
    //
    // authenticatedUsername must come from the server's
    // authenticated session, not a submitted form field.
    // --------------------------------------------------

    public SubmissionResult submitAuthenticatedRequest(
            String authenticatedUsername,
            GroomingRequestForm form
    ) throws IOException {

        validateForm(form);

        CustomerMatch customerMatch =
                identificationService
                        .identifyAuthenticatedCustomer(
                                authenticatedUsername,
                                form
                        );

        return submitRequest(
                form,
                customerMatch
        );
    }

    // --------------------------------------------------
    // Shared submission workflow.
    // --------------------------------------------------

    private SubmissionResult submitRequest(
            GroomingRequestForm form,
            CustomerMatch customerMatch
    ) throws IOException {

        // 1. Validate vaccine upload requirements.

        vaccineEligibilityService.validateSubmission(
                customerMatch,
                form
        );

        // 2. Calculate the estimate on the server.
        // No prices are accepted from the client.

        GroomingEstimate estimate =
                pricingService.calculateEstimate(
                        form.getWeightRange(),
                        form.getCoatType(),
                        form.getAddOns()
                );

        // 3. Store the document, if supplied.

        StoredDocument storedDocument = null;

        if (form.getVaccineRecord() != null
                && !form.getVaccineRecord().isEmpty()) {

            storedDocument = storeWithRollbackCleanup(form);
        }

        // 4. Find or create the grooming client.

        GroomingClient client =
                resolveGroomingClient(
                        customerMatch,
                        form
                );

        // 5. Create the pending grooming request.

        GroomingRequest request =
                createGroomingRequest(
                        client,
                        form
                );

        // 6. Save the estimated service breakdown.

        saveEstimatedServiceItems(
                request,
                estimate
        );

        // 7. Save document metadata, if a file was uploaded.

        if (storedDocument != null) {

            saveDocumentMetadata(
                    client,
                    request,
                    form,
                    storedDocument
            );
        }

        // Flush pending persistence operations.
        // The transaction still commits after this method
        // completes successfully.

        requestRepository.flush();

// Send the confirmation only after the request,
// estimated services and document metadata commit.

        notificationService.scheduleRequestConfirmation(
                request,
                estimate
        );

        return new SubmissionResult(
                request.getId(),
                estimate
        );
    }

    // --------------------------------------------------
    // Validate incoming request information.
    // --------------------------------------------------

    private void validateForm(
            GroomingRequestForm form
    ) {

        if (form == null) {

            throw new IllegalArgumentException(
                    "Grooming request information is required."
            );
        }

        Set<ConstraintViolation<GroomingRequestForm>>
                violations = validator.validate(form);

        if (!violations.isEmpty()) {

            throw new ConstraintViolationException(
                    violations
            );
        }
    }

    // --------------------------------------------------
    // Find or create the appropriate grooming profile.
    // --------------------------------------------------

    private GroomingClient resolveGroomingClient(
            CustomerMatch match,
            GroomingRequestForm form
    ) {

        // Reuse an existing matched grooming profile.

        if (match.groomingClientId() != null) {

            GroomingClient client = clientRepository
                    .findById(match.groomingClientId())
                    .orElseThrow(() ->
                            new IllegalStateException(
                                    "Grooming client is no longer available."
                            )
                    );

            if (match.userId() != null) {

                User user = findActiveCustomer(
                        match.userId()
                );

                if (client.getUser() != null
                        && !user.getId().equals(
                        client.getUser().getId()
                )) {

                    throw new IllegalStateException(
                            "Conflicting grooming customer association."
                    );
                }

                // Link an existing grooming-only profile
                // only when the daycare customer is authenticated.

                if (client.getUser() == null
                        && match.type()
                        == MatchType.AUTHENTICATED_DAYCARE) {

                    client.setUser(user);

                    client = clientRepository.save(client);
                }
            }

            // Do not overwrite existing client contact details.

            return client;
        }

        User linkedUser = null;

        if (match.userId() != null) {

            linkedUser = findActiveCustomer(
                    match.userId()
            );

            // Check again before creating a profile.

            GroomingClient existing = clientRepository
                    .findByUserId(linkedUser.getId())
                    .orElse(null);

            if (existing != null) {
                return existing;
            }
        }

        // Create a new grooming customer.
        // A daycare User account is not created.

        GroomingClient client = new GroomingClient();

        client.setFullName(
                form.getClientName().trim()
        );

        client.setEmail(
                normalizeEmail(
                        form.getClientEmail()
                )
        );

        client.setPhone(
                normalizePhone(
                        form.getClientPhone()
                )
        );

        client.setUser(linkedUser);

        return clientRepository.save(client);
    }

    // --------------------------------------------------
    // Confirm an existing customer account is still active.
    // --------------------------------------------------

    private User findActiveCustomer(Long userId) {

        User user = userRepository.findById(userId)
                .orElseThrow(() ->
                        new IllegalStateException(
                                "Customer account is no longer available."
                        )
                );

        if (!user.isEnabled()
                || !"CUSTOMER".equalsIgnoreCase(
                user.getRole()
        )) {

            throw new IllegalStateException(
                    "Customer account is no longer available."
            );
        }

        return user;
    }

    // --------------------------------------------------
    // Create pending grooming request.
    // --------------------------------------------------

    private GroomingRequest createGroomingRequest(
            GroomingClient client,
            GroomingRequestForm form
    ) {

        GroomingRequest request = new GroomingRequest();

        request.setGroomingClient(client);

        // Preserve a snapshot of the submitted information.

        request.setClientName(
                form.getClientName().trim()
        );

        request.setClientEmail(
                normalizeEmail(
                        form.getClientEmail()
                )
        );

        request.setClientPhone(
                normalizePhone(
                        form.getClientPhone()
                )
        );

        request.setDogName(
                form.getDogName().trim()
        );

        request.setWeightRange(
                form.getWeightRange()
        );

        request.setCoatType(
                form.getCoatType()
        );

        request.setMuzzleRequired(
                form.isMuzzleRequired()
        );

        request.setCustomerNote(
                normalizeOptionalText(
                        form.getCustomerNote()
                )
        );

        request.setStatus(
                GroomingRequestStatus.PENDING
        );

        return requestRepository.save(request);
    }

    // --------------------------------------------------
    // Save the original estimated services.
    // --------------------------------------------------

    private void saveEstimatedServiceItems(
            GroomingRequest request,
            GroomingEstimate estimate
    ) {

        List<GroomingServiceItem> items =
                new ArrayList<>();

        // Base grooming is always included.

        items.add(
                createEstimatedItem(
                        request,
                        "BASE_GROOMING",
                        "Base Grooming",
                        estimate.basePrice()
                )
        );

        // Store all selected add-ons and their original
        // estimated price ranges.

        for (
                Map.Entry<GroomingAddOn, GroomingPriceRange>
                        entry : estimate.addOnPrices().entrySet()
        ) {

            GroomingAddOn addOn = entry.getKey();

            GroomingPriceRange price = entry.getValue();

            items.add(
                    createEstimatedItem(
                            request,
                            addOn.name(),
                            addOn.getDisplayName(),
                            price
                    )
            );
        }

        serviceItemRepository.saveAll(items);
    }

    private GroomingServiceItem createEstimatedItem(
            GroomingRequest request,
            String serviceCode,
            String serviceName,
            GroomingPriceRange price
    ) {

        GroomingServiceItem item =
                new GroomingServiceItem();

        item.setGroomingRequest(request);

        item.setServiceCode(serviceCode);

        item.setServiceName(serviceName);

        item.setPricingStage(
                GroomingPricingStage.ESTIMATED
        );

        item.setMinimumPrice(
                price.minimum()
        );

        item.setMaximumPrice(
                price.maximum()
        );

        return item;
    }

    // --------------------------------------------------
    // Save vaccine document metadata.
    // --------------------------------------------------

    private void saveDocumentMetadata(
            GroomingClient client,
            GroomingRequest request,
            GroomingRequestForm form,
            StoredDocument storedDocument
    ) {

        GroomingDocument document =
                new GroomingDocument();

        document.setGroomingClient(client);

        document.setGroomingRequest(request);

        document.setFileName(
                storedDocument.fileName()
        );

        document.setFilePath(
                storedDocument.filePath()
        );

        document.setFileType(
                storedDocument.fileType()
        );

        document.setSizeBytes(
                storedDocument.sizeBytes()
        );

        document.setExpirationDate(
                form.getVaccineExpirationDate()
        );

        // Verification fields remain unused.

        documentRepository.save(document);
    }

    // --------------------------------------------------
    // Store document and register transactional cleanup.
    // --------------------------------------------------

    private StoredDocument storeWithRollbackCleanup(
            GroomingRequestForm form
    ) throws IOException {

        if (!TransactionSynchronizationManager
                .isActualTransactionActive()
                || !TransactionSynchronizationManager
                .isSynchronizationActive()) {

            throw new IllegalStateException(
                    "An active transaction is required "
                            + "for grooming document storage."
            );
        }

        StoredDocument storedDocument =
                documentService.storeDocument(
                        form.getVaccineRecord()
                );

        try {

            TransactionSynchronizationManager
                    .registerSynchronization(
                            new TransactionSynchronization() {

                                @Override
                                public void afterCompletion(
                                        int status
                                ) {

                                    if (status == STATUS_ROLLED_BACK) {

                                        cleanupDocument(
                                                storedDocument
                                        );

                                    } else if (
                                            status == STATUS_UNKNOWN
                                    ) {

                                        // Do not delete automatically
                                        // if commit status is uncertain.

                                        log.warn(
                                                "Unknown transaction status "
                                                        + "for grooming document: {}",
                                                storedDocument.filePath()
                                        );
                                    }
                                }
                            }
                    );

        } catch (RuntimeException exception) {

            // Clean up immediately if registration fails.

            try {

                documentService.deleteStoredDocument(
                        storedDocument
                );

            } catch (IOException cleanupException) {

                exception.addSuppressed(
                        cleanupException
                );
            }

            throw exception;
        }

        return storedDocument;
    }

    private void cleanupDocument(
            StoredDocument storedDocument
    ) {

        try {

            documentService.deleteStoredDocument(
                    storedDocument
            );

        } catch (IOException | RuntimeException exception) {

            log.error(
                    "Failed to clean up rolled-back grooming document: {}",
                    storedDocument.filePath(),
                    exception
            );
        }
    }

    // --------------------------------------------------
    // Normalize submitted information.
    // --------------------------------------------------

    private String normalizeEmail(String email) {

        return email.trim()
                .toLowerCase(Locale.ROOT);
    }

    private String normalizePhone(String phone) {

        return phone.replaceAll("\\D", "");
    }

    private String normalizeOptionalText(String text) {

        if (text == null || text.isBlank()) {
            return null;
        }

        return text.trim();
    }
}