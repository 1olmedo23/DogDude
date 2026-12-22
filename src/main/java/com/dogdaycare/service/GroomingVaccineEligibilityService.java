package com.dogdaycare.service;

import com.dogdaycare.dto.GroomingRequestForm;
import com.dogdaycare.model.GroomingDocument;
import com.dogdaycare.repository.GroomingDocumentRepository;
import com.dogdaycare.service
        .GroomingCustomerIdentificationService.CustomerMatch;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;

@Service
@Transactional(readOnly = true)
public class GroomingVaccineEligibilityService {

    private final GroomingDocumentRepository documentRepository;
    private final GroomingDocumentService documentService;
    private final Clock businessClock;

    public GroomingVaccineEligibilityService(
            GroomingDocumentRepository documentRepository,
            GroomingDocumentService documentService,
            Clock businessClock
    ) {

        this.documentRepository = documentRepository;
        this.documentService = documentService;
        this.businessClock = businessClock;
    }

    // --------------------------------------------------
    // Determine whether the customer needs to upload
    // a new vaccine record.
    // --------------------------------------------------

    public boolean requiresNewUpload(
            CustomerMatch customerMatch
    ) {

        Objects.requireNonNull(
                customerMatch,
                "Customer identification is required."
        );

        return switch (customerMatch.type()) {

            case AUTHENTICATED_DAYCARE,
                 APPROVED_DAYCARE_CANDIDATE ->

                    customerMatch.userId() == null;

            case RETURNING_GROOMING_CANDIDATE ->

                    !hasAvailableNonExpiredRecord(
                            customerMatch.groomingClientId()
                    );

            case NEW_GROOMING,
                 AMBIGUOUS -> true;
        };
    }

    // --------------------------------------------------
    // Check returning grooming customer's records.
    // --------------------------------------------------

    private boolean hasAvailableNonExpiredRecord(
            Long groomingClientId
    ) {

        if (groomingClientId == null) {
            return false;
        }

        LocalDate today = LocalDate.now(businessClock);

        List<GroomingDocument> documents =
                documentRepository
                        .findByGroomingClientIdAndExpirationDateGreaterThanEqualOrderByExpirationDateDesc(
                                groomingClientId,
                                today
                        );

        return documents.stream()
                .anyMatch(documentService::isDocumentAvailable);
    }

    // --------------------------------------------------
    // Validate the vaccine portion of a grooming request.
    // --------------------------------------------------

    public void validateSubmission(
            CustomerMatch customerMatch,
            GroomingRequestForm form
    ) {

        Objects.requireNonNull(
                customerMatch,
                "Customer identification is required."
        );

        Objects.requireNonNull(
                form,
                "Grooming request information is required."
        );

        MultipartFile vaccineRecord =
                form.getVaccineRecord();

        boolean hasUpload = vaccineRecord != null
                && !vaccineRecord.isEmpty();

        if (!hasUpload) {

            if (requiresNewUpload(customerMatch)) {

                throw new IllegalArgumentException(
                        "Please upload a current vaccine record "
                                + "and provide its expiration date."
                );
            }

            return;
        }

        // Any newly uploaded vaccine record must have
        // an accompanying expiration date.

        LocalDate expirationDate =
                form.getVaccineExpirationDate();

        if (expirationDate == null) {

            throw new IllegalArgumentException(
                    "Please provide an expiration date "
                            + "for the uploaded vaccine record."
            );
        }

        LocalDate today = LocalDate.now(businessClock);

        if (expirationDate.isBefore(today)) {

            throw new IllegalArgumentException(
                    "Please provide a vaccine record "
                            + "that has not expired."
            );
        }
    }
}