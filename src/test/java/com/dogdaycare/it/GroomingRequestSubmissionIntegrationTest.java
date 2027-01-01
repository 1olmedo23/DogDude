package com.dogdaycare.it;

import com.dogdaycare.config.BusinessTimeConfig;
import com.dogdaycare.dto.GroomingRequestForm;
import com.dogdaycare.model.*;
import com.dogdaycare.repository.*;
import com.dogdaycare.service.*;
import com.dogdaycare.service
        .GroomingDocumentService.StoredDocument;
import com.dogdaycare.service
        .GroomingRequestService.SubmissionResult;

import jakarta.validation.ConstraintViolationException;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.autoconfigure.validation.ValidationAutoConfiguration;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.transaction.TestTransaction;
import com.dogdaycare.service.GroomingNotificationService;
import org.springframework.boot.test.mock.mockito.MockBean;

import java.io.IOException;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

@DataJpaTest
@ActiveProfiles("test")
@Import({
        GroomingRequestService.class,
        GroomingCustomerIdentificationService.class,
        GroomingVaccineEligibilityService.class,
        GroomingPricingService.class,
        BusinessTimeConfig.class
})
@ImportAutoConfiguration(ValidationAutoConfiguration.class)
class GroomingRequestSubmissionIntegrationTest {

    @Autowired
    private GroomingRequestService requestService;

    @Autowired
    private GroomingClientRepository clientRepository;

    @Autowired
    private GroomingRequestRepository requestRepository;

    @Autowired
    private GroomingServiceItemRepository
            serviceItemRepository;

    @Autowired
    private GroomingDocumentRepository documentRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private EvaluationRepository evaluationRepository;

    @Autowired
    private TestEntityManager entityManager;

    @Autowired
    private Clock businessClock;

    @MockBean
    private GroomingDocumentService documentService;

    @MockBean
    private GroomingNotificationService notificationService;

    // --------------------------------------------------
    // TEST 1: Complete grooming-only customer submission.
    // --------------------------------------------------

    @Test
    void savesNewCustomerRequestServicesAndDocument()
            throws IOException {

        GroomingRequestForm form = validForm();

        StoredDocument stored = prepareUpload(form);

        SubmissionResult result =
                requestService.submitPublicRequest(form);

        flushAndClear();

        GroomingRequest request = requestRepository
                .findById(result.requestId())
                .orElseThrow();

        assertThat(request.getStatus())
                .isEqualTo(GroomingRequestStatus.PENDING);

        assertThat(request.getDogName())
                .isEqualTo("Buddy");

        assertThat(request.getClientPhone())
                .isEqualTo("2065551234");

        assertThat(request.getCustomerNote())
                .isEqualTo("Please call before scheduling.");

        assertThat(request.getGroomingClient().getUser())
                .isNull();

        Long clientId =
                request.getGroomingClient().getId();

        assertThat(result.estimate().total().minimum())
                .isEqualByComparingTo("165.00");

        assertThat(result.estimate().total().maximum())
                .isEqualByComparingTo("260.00");

        List<GroomingServiceItem> items =
                serviceItemRepository
                        .findByGroomingRequestIdAndPricingStageOrderByIdAsc(
                                request.getId(),
                                GroomingPricingStage.ESTIMATED
                        );

        assertThat(items)
                .extracting(GroomingServiceItem::getServiceCode)
                .containsExactly(
                        "BASE_GROOMING",
                        "HAIRCUT",
                        "NAIL_TRIM_AND_GRIND"
                );

        GroomingServiceItem haircut = items.stream()
                .filter(item ->
                        "HAIRCUT".equals(
                                item.getServiceCode()
                        )
                )
                .findFirst()
                .orElseThrow();

        assertThat(haircut.getMinimumPrice())
                .isEqualByComparingTo("45.00");

        assertThat(haircut.getMaximumPrice())
                .isEqualByComparingTo("140.00");

        assertThat(
                serviceItemRepository
                        .findByGroomingRequestIdOrderByIdAsc(
                                request.getId()
                        )
        ).hasSize(3);

        List<GroomingDocument> documents =
                documentRepository
                        .findByGroomingClientIdOrderByCreatedAtDesc(
                                clientId
                        );

        assertThat(documents).hasSize(1);

        GroomingDocument document = documents.get(0);

        assertThat(document.getGroomingRequest().getId())
                .isEqualTo(request.getId());

        assertThat(document.getFilePath())
                .isEqualTo(stored.filePath());

        assertThat(document.getExpirationDate())
                .isEqualTo(
                        form.getVaccineExpirationDate()
                );

        assertThat(document.getVerifiedAt()).isNull();

        assertThat(document.getVerifiedBy()).isNull();

        assertThat(userRepository.count())
                .isZero();
    }

    // --------------------------------------------------
    // TEST 2: Public approved daycare customer exemption.
    // --------------------------------------------------

    @Test
    void acceptsApprovedDaycareCustomerWithoutUpload()
            throws IOException {

        User user = createApprovedUser();

        GroomingRequestForm form = validForm();

        SubmissionResult result =
                requestService.submitPublicRequest(form);

        flushAndClear();

        GroomingRequest request = requestRepository
                .findById(result.requestId())
                .orElseThrow();

        assertThat(request.getGroomingClient().getUser().getId())
                .isEqualTo(user.getId());

        assertThat(request.getStatus())
                .isEqualTo(GroomingRequestStatus.PENDING);

        assertThat(
                documentRepository
                        .findByGroomingRequestIdOrderByCreatedAtDesc(
                                request.getId()
                        )
        ).isEmpty();

        verify(documentService, never())
                .storeDocument(any());
    }

    // --------------------------------------------------
    // TEST 3: Authenticated daycare customer with new dog.
    // --------------------------------------------------

    @Test
    void acceptsAuthenticatedCustomerWithNewDog()
            throws IOException {

        User user = createApprovedUser();

        GroomingRequestForm form = validForm();

        form.setDogName("New Dog");

        SubmissionResult result =
                requestService.submitAuthenticatedRequest(
                        user.getUsername(),
                        form
                );

        flushAndClear();

        GroomingRequest request = requestRepository
                .findById(result.requestId())
                .orElseThrow();

        assertThat(request.getDogName())
                .isEqualTo("New Dog");

        assertThat(request.getGroomingClient().getUser().getId())
                .isEqualTo(user.getId());

        verify(documentService, never())
                .storeDocument(any());
    }

    // --------------------------------------------------
    // TEST 4: Returning grooming customer reuses profile
    // and existing vaccine record.
    // --------------------------------------------------

    @Test
    void reusesReturningCustomerWithoutOverwritingProfile()
            throws IOException {

        GroomingRequestForm firstForm = validForm();

        prepareUpload(firstForm);

        SubmissionResult firstResult =
                requestService.submitPublicRequest(firstForm);

        GroomingRequest firstRequest = requestRepository
                .findById(firstResult.requestId())
                .orElseThrow();

        Long originalClientId =
                firstRequest.getGroomingClient().getId();

        when(documentService.isDocumentAvailable(
                any(GroomingDocument.class)
        )).thenReturn(true);

        GroomingRequestForm secondForm = validForm();

        secondForm.setClientPhone("2065559999");

        SubmissionResult secondResult =
                requestService.submitPublicRequest(secondForm);

        flushAndClear();

        GroomingRequest secondRequest = requestRepository
                .findById(secondResult.requestId())
                .orElseThrow();

        assertThat(
                secondRequest.getGroomingClient().getId()
        ).isEqualTo(originalClientId);

        assertThat(
                secondRequest.getGroomingClient().getPhone()
        ).isEqualTo("2065551234");

        assertThat(secondRequest.getClientPhone())
                .isEqualTo("2065559999");

        assertThat(
                requestRepository
                        .findByGroomingClientIdOrderByCreatedAtDesc(
                                originalClientId
                        )
        ).hasSize(2);

        assertThat(
                documentRepository
                        .findByGroomingClientIdOrderByCreatedAtDesc(
                                originalClientId
                        )
        ).hasSize(1);

        verify(documentService, times(1))
                .storeDocument(any());
    }

    // --------------------------------------------------
    // TEST 5: New customer without required upload.
    // --------------------------------------------------

    @Test
    void rejectsNewCustomerWithoutVaccineUpload() {

        GroomingRequestForm form = validForm();

        assertThatThrownBy(() ->
                requestService.submitPublicRequest(form)
        )
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining(
                        "Please upload a current vaccine record"
                );

        assertThat(clientRepository.count()).isZero();

        assertThat(requestRepository.count()).isZero();

        assertThat(serviceItemRepository.count()).isZero();

        assertThat(documentRepository.count()).isZero();
    }

    // --------------------------------------------------
    // TEST 6: Invalid nail selection is rejected before
    // physical document storage.
    // --------------------------------------------------

    @Test
    void rejectsConflictingNailServicesBeforeStorage()
            throws IOException {

        GroomingRequestForm form = validForm();

        prepareUpload(form);

        form.setAddOns(List.of(
                GroomingAddOn.NAIL_TRIM,
                GroomingAddOn.NAIL_GRIND
        ));

        assertThatThrownBy(() ->
                requestService.submitPublicRequest(form)
        )
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining(
                        "Select only one nail service"
                );

        assertThat(requestRepository.count()).isZero();

        verify(documentService, never())
                .storeDocument(any());
    }

    // --------------------------------------------------
    // TEST 7: Invalid submitted information.
    // --------------------------------------------------

    @Test
    void rejectsInvalidRequestFormBeforePersistence() {

        GroomingRequestForm form = validForm();

        form.setCustomerNote("a".repeat(251));

        assertThatThrownBy(() ->
                requestService.submitPublicRequest(form)
        )
                .isInstanceOf(
                        ConstraintViolationException.class
                );

        assertThat(clientRepository.count()).isZero();

        assertThat(requestRepository.count()).isZero();

        verifyNoInteractions(documentService);
    }

    // --------------------------------------------------
    // TEST 8: Transaction rollback cleans up uploaded file.
    // --------------------------------------------------

    @Test
    void cleansUpStoredDocumentWhenTransactionRollsBack()
            throws IOException {
        clearInvocations(documentService);

        GroomingRequestForm form = validForm();

        StoredDocument stored = prepareUpload(form);

        SubmissionResult result =
                requestService.submitPublicRequest(form);

        Long requestId = result.requestId();

        // File must remain available while the transaction
        // is still in progress.

        verify(documentService, never())
                .deleteStoredDocument(stored);

        assertThat(
                requestRepository.findById(requestId)
        ).isPresent();

        // Explicitly end the test transaction with rollback.

        TestTransaction.flagForRollback();

        TestTransaction.end();

        // Verify rollback synchronization was executed.

        verify(documentService, times(1))
                .deleteStoredDocument(stored);

        // Query again in a new transaction.

        TestTransaction.start();

        assertThat(
                requestRepository.findById(requestId)
        ).isEmpty();

        assertThat(clientRepository.count()).isZero();

        assertThat(serviceItemRepository.count()).isZero();

        assertThat(documentRepository.count()).isZero();
    }

    // --------------------------------------------------
    // Helpers
    // --------------------------------------------------

    private GroomingRequestForm validForm() {

        GroomingRequestForm form =
                new GroomingRequestForm();

        form.setClientName("Jane Smith");

        form.setClientEmail("jane@test.local");

        form.setClientPhone("(206) 555-1234");

        form.setDogName("Buddy");

        form.setWeightRange(
                GroomingWeightRange.LBS_75_100
        );

        form.setCoatType(
                GroomingCoatType.FLUFFY_LONG
        );

        form.setAddOns(List.of(
                GroomingAddOn.HAIRCUT,
                GroomingAddOn.NAIL_TRIM_AND_GRIND
        ));

        form.setMuzzleRequired(false);

        form.setCustomerNote(
                "Please call before scheduling."
        );

        return form;
    }

    private StoredDocument prepareUpload(
            GroomingRequestForm form
    ) throws IOException {

        MockMultipartFile upload =
                new MockMultipartFile(
                        "vaccineRecord",
                        "vaccine.pdf",
                        "application/pdf",
                        "%PDF-1.4 test document".getBytes(
                                java.nio.charset.StandardCharsets.US_ASCII
                        )
                );

        StoredDocument stored = new StoredDocument(
                "vaccine.pdf",
                "/test/grooming/document.pdf",
                "application/pdf",
                upload.getSize()
        );

        form.setVaccineRecord(upload);

        form.setVaccineExpirationDate(
                LocalDate.now(businessClock)
                        .plusMonths(6)
        );

        when(documentService.storeDocument(upload))
                .thenReturn(stored);

        return stored;
    }

    private User createApprovedUser() {

        User user = new User();

        user.setUsername("jane@test.local");

        user.setPassword("{noop}test-password");

        user.setRole("CUSTOMER");

        user.setEnabled(true);

        user = userRepository.save(user);

        EvaluationRequest evaluation =
                new EvaluationRequest();

        evaluation.setClientName("Jane Smith");

        evaluation.setEmail("jane@test.local");

        evaluation.setPhone("2065551234");

        evaluation.setDogName("Buddy");

        evaluation.setDogBreed("Poodle");

        evaluation.setApproved(true);

        evaluation.setCreatedAt(
                LocalDateTime.now(businessClock)
        );

        evaluationRepository.save(evaluation);

        return user;
    }

    private void flushAndClear() {

        entityManager.flush();

        entityManager.clear();
    }
}