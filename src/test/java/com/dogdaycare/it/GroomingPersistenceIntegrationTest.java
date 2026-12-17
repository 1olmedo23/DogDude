package com.dogdaycare.it;

import com.dogdaycare.model.*;
import com.dogdaycare.repository.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;
import org.springframework.test.context.ActiveProfiles;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;

import static org.assertj.core.api.Assertions.assertThat;

@DataJpaTest
@ActiveProfiles("test")
class GroomingPersistenceIntegrationTest {

    @Autowired
    private TestEntityManager entityManager;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private GroomingClientRepository clientRepository;

    @Autowired
    private GroomingRequestRepository requestRepository;

    @Autowired
    private GroomingServiceItemRepository serviceItemRepository;

    @Autowired
    private GroomingDocumentRepository documentRepository;

    @Autowired
    private GroomingClientNoteRepository noteRepository;

    // --------------------------------------------------
    // TEST 1: Approved and grooming-only customers
    // --------------------------------------------------

    @Test
    void persistsApprovedAndGroomingOnlyClients() {

        User customer = createUser(
                "approved@test.local",
                "Approved Customer",
                "CUSTOMER"
        );

        GroomingClient approvedClient = createClient(
                "Approved Customer",
                "approved@test.local",
                customer
        );

        GroomingClient groomingOnlyClient = createClient(
                "Grooming Customer",
                "grooming@test.local",
                null
        );

        flushAndClear();

        GroomingClient savedApprovedClient = clientRepository
                .findByUserId(customer.getId())
                .orElseThrow();

        GroomingClient savedGroomingOnlyClient = clientRepository
                .findById(groomingOnlyClient.getId())
                .orElseThrow();

        assertThat(savedApprovedClient.getId())
                .isEqualTo(approvedClient.getId());

        assertThat(savedApprovedClient.getUser().getId())
                .isEqualTo(customer.getId());

        assertThat(savedGroomingOnlyClient.getUser())
                .isNull();

        assertThat(savedGroomingOnlyClient.getFullName())
                .isEqualTo("Grooming Customer");

        assertThat(savedGroomingOnlyClient.getCreatedAt())
                .isNotNull();

        assertThat(savedGroomingOnlyClient.getUpdatedAt())
                .isNotNull();
    }

    // --------------------------------------------------
    // TEST 2: Normalized client identity matching
    // --------------------------------------------------

    @Test
    void matchesClientsWithoutCaseOrSurroundingWhitespace() {

        GroomingClient first = createClient(
                "Jane Smith",
                "jane@test.local",
                null
        );

        GroomingClient second = createClient(
                " JANE SMITH ",
                " JANE@TEST.LOCAL ",
                null
        );

        createClient(
                "Different Customer",
                "jane@test.local",
                null
        );

        createClient(
                "Jane Smith",
                "different@test.local",
                null
        );

        flushAndClear();

        assertThat(clientRepository.findMatchingClients(
                " Jane@Test.Local ",
                " jane smith "
        ))
                .extracting(GroomingClient::getId)
                .containsExactlyInAnyOrder(
                        first.getId(),
                        second.getId()
                );

        assertThat(clientRepository.findMatchingClients(
                "jane@test.local",
                "Unknown Customer"
        ))
                .isEmpty();

        assertThat(clientRepository.findMatchingClients(
                "unknown@test.local",
                "Jane Smith"
        ))
                .isEmpty();
    }

    // --------------------------------------------------
    // TEST 3: Grooming requests and appointments
    // --------------------------------------------------

    @Test
    void retrievesRequestsByClientStatusAndAppointmentOrder() {

        GroomingClient client = createClient(
                "Test Customer",
                "customer@test.local",
                null
        );

        GroomingClient otherClient = createClient(
                "Other Customer",
                "other@test.local",
                null
        );

        LocalDate appointmentDate = LocalDate.of(
                2026, 12, 20
        );

        GroomingRequest afternoon = createRequest(
                client,
                "Buddy",
                GroomingRequestStatus.SCHEDULED,
                appointmentDate,
                LocalTime.of(14, 0)
        );

        GroomingRequest morning = createRequest(
                client,
                "Max",
                GroomingRequestStatus.SCHEDULED,
                appointmentDate,
                LocalTime.of(9, 0)
        );

        GroomingRequest nextDay = createRequest(
                otherClient,
                "Bella",
                GroomingRequestStatus.SCHEDULED,
                appointmentDate.plusDays(1),
                LocalTime.of(8, 0)
        );

        GroomingRequest pending = createRequest(
                client,
                "Buddy",
                GroomingRequestStatus.PENDING,
                null,
                null
        );

        flushAndClear();

        assertThat(requestRepository
                .findByGroomingClientIdOrderByCreatedAtDesc(
                        client.getId()
                ))
                .extracting(GroomingRequest::getId)
                .containsExactlyInAnyOrder(
                        afternoon.getId(),
                        morning.getId(),
                        pending.getId()
                );

        assertThat(requestRepository
                .findByStatusOrderByCreatedAtAsc(
                        GroomingRequestStatus.PENDING
                ))
                .extracting(GroomingRequest::getId)
                .containsExactly(pending.getId());

        assertThat(requestRepository
                .findByStatusOrderByAppointmentDateAscAppointmentTimeAsc(
                        GroomingRequestStatus.SCHEDULED
                ))
                .extracting(GroomingRequest::getId)
                .containsExactly(
                        morning.getId(),
                        afternoon.getId(),
                        nextDay.getId()
                );

        assertThat(requestRepository
                .findByStatusAndAppointmentDateOrderByAppointmentTimeAsc(
                        GroomingRequestStatus.SCHEDULED,
                        appointmentDate
                ))
                .extracting(GroomingRequest::getId)
                .containsExactly(
                        morning.getId(),
                        afternoon.getId()
                );

        assertThat(requestRepository.countByStatus(
                GroomingRequestStatus.SCHEDULED
        ))
                .isEqualTo(3);

        assertThat(requestRepository
                .existsByGroomingClientIdAndDogNameIgnoreCase(
                        client.getId(),
                        "BUDDY"
                ))
                .isTrue();

        assertThat(requestRepository
                .existsByGroomingClientIdAndDogNameIgnoreCase(
                        client.getId(),
                        "Bella"
                ))
                .isFalse();
    }

    // --------------------------------------------------
    // TEST 4: Independent pricing stages
    // --------------------------------------------------

    @Test
    void preservesEstimatedAgreedAndFinalPricingSeparately() {

        GroomingClient client = createClient(
                "Pricing Customer",
                "pricing@test.local",
                null
        );

        GroomingRequest request = createRequest(
                client,
                "Buddy",
                GroomingRequestStatus.PENDING,
                null,
                null
        );

        // Original estimate.

        createServiceItem(
                request,
                "BASE_GROOMING",
                "Base grooming",
                GroomingPricingStage.ESTIMATED,
                "95.00",
                "95.00"
        );

        GroomingServiceItem estimatedHaircut = createServiceItem(
                request,
                "HAIRCUT",
                "Haircut",
                GroomingPricingStage.ESTIMATED,
                "45.00",
                "140.00"
        );

        // Agreed services after phone consultation.

        createServiceItem(
                request,
                "BASE_GROOMING",
                "Base grooming",
                GroomingPricingStage.AGREED,
                "95.00",
                "95.00"
        );

        GroomingServiceItem agreedHaircut = createServiceItem(
                request,
                "HAIRCUT",
                "Haircut",
                GroomingPricingStage.AGREED,
                "45.00",
                "140.00"
        );

        createServiceItem(
                request,
                "NAIL_TRIM_AND_GRIND",
                "Nail trim + grind",
                GroomingPricingStage.AGREED,
                "25.00",
                "25.00"
        );

        request.setStatus(GroomingRequestStatus.SCHEDULED);
        request.setAppointmentDate(
                LocalDate.of(2026, 12, 20)
        );
        request.setAppointmentTime(
                LocalTime.of(10, 0)
        );

        requestRepository.save(request);

        // Final services and actual charges.

        createServiceItem(
                request,
                "BASE_GROOMING",
                "Base grooming",
                GroomingPricingStage.FINAL,
                "95.00",
                "95.00"
        );

        GroomingServiceItem finalHaircut = createServiceItem(
                request,
                "HAIRCUT",
                "Haircut",
                GroomingPricingStage.FINAL,
                "85.00",
                "85.00"
        );

        createServiceItem(
                request,
                "NAIL_TRIM_AND_GRIND",
                "Nail trim + grind",
                GroomingPricingStage.FINAL,
                "25.00",
                "25.00"
        );

        request.setStatus(GroomingRequestStatus.COMPLETED);
        request.setCompletedAt(Instant.now());
        requestRepository.save(request);

        flushAndClear();

        assertThat(serviceItemRepository
                .findByGroomingRequestIdAndPricingStageOrderByIdAsc(
                        request.getId(),
                        GroomingPricingStage.ESTIMATED
                ))
                .hasSize(2);

        assertThat(serviceItemRepository
                .findByGroomingRequestIdAndPricingStageOrderByIdAsc(
                        request.getId(),
                        GroomingPricingStage.AGREED
                ))
                .hasSize(3);

        assertThat(serviceItemRepository
                .findByGroomingRequestIdAndPricingStageOrderByIdAsc(
                        request.getId(),
                        GroomingPricingStage.FINAL
                ))
                .hasSize(3);

        assertThat(serviceItemRepository
                .findByGroomingRequestIdOrderByIdAsc(
                        request.getId()
                ))
                .hasSize(8);

        GroomingServiceItem savedEstimatedHaircut =
                serviceItemRepository
                        .findById(estimatedHaircut.getId())
                        .orElseThrow();

        GroomingServiceItem savedAgreedHaircut =
                serviceItemRepository
                        .findById(agreedHaircut.getId())
                        .orElseThrow();

        GroomingServiceItem savedFinalHaircut =
                serviceItemRepository
                        .findById(finalHaircut.getId())
                        .orElseThrow();

        assertThat(savedEstimatedHaircut.getMinimumPrice())
                .isEqualByComparingTo("45.00");

        assertThat(savedEstimatedHaircut.getMaximumPrice())
                .isEqualByComparingTo("140.00");

        assertThat(savedAgreedHaircut.getMinimumPrice())
                .isEqualByComparingTo("45.00");

        assertThat(savedAgreedHaircut.getMaximumPrice())
                .isEqualByComparingTo("140.00");

        assertThat(savedFinalHaircut.getMinimumPrice())
                .isEqualByComparingTo("85.00");

        assertThat(savedFinalHaircut.getMaximumPrice())
                .isEqualByComparingTo("85.00");

        assertThat(serviceItemRepository
                .existsByGroomingRequestIdAndPricingStage(
                        request.getId(),
                        GroomingPricingStage.FINAL
                ))
                .isTrue();

        GroomingRequest completedRequest = requestRepository
                .findById(request.getId())
                .orElseThrow();

        assertThat(completedRequest.getStatus())
                .isEqualTo(GroomingRequestStatus.COMPLETED);

        assertThat(completedRequest.getCompletedAt())
                .isNotNull();
    }

    // --------------------------------------------------
    // TEST 5: Vaccine records and expiration dates
    // --------------------------------------------------

    @Test
    void retrievesVaccineDocumentsByOwnerAndExpiration() {

        LocalDate today = LocalDate.of(2026, 12, 16);

        User groomer = createUser(
                "groomer@test.local",
                "Test Groomer",
                "GROOMER"
        );

        GroomingClient client = createClient(
                "Vaccine Customer",
                "vaccine@test.local",
                null
        );

        GroomingClient otherClient = createClient(
                "Other Vaccine Customer",
                "other-vaccine@test.local",
                null
        );

        GroomingRequest request = createRequest(
                client,
                "Buddy",
                GroomingRequestStatus.PENDING,
                null,
                null
        );

        GroomingDocument current = createDocument(
                client,
                request,
                "current.pdf",
                today.plusMonths(6),
                groomer
        );

        GroomingDocument expired = createDocument(
                client,
                null,
                "expired.pdf",
                today.minusDays(1),
                groomer
        );

        GroomingDocument expiresToday = createDocument(
                client,
                null,
                "expires-today.pdf",
                today,
                groomer
        );

        GroomingDocument unverified = createDocument(
                client,
                request,
                "unverified.pdf",
                today.plusYears(1),
                null
        );

        createDocument(
                otherClient,
                null,
                "other-client.pdf",
                today.plusYears(1),
                groomer
        );

        flushAndClear();

        assertThat(documentRepository
                .findByGroomingClientIdOrderByCreatedAtDesc(
                        client.getId()
                ))
                .hasSize(4);

        assertThat(documentRepository
                .findByGroomingRequestIdOrderByCreatedAtDesc(
                        request.getId()
                ))
                .extracting(GroomingDocument::getId)
                .containsExactlyInAnyOrder(
                        current.getId(),
                        unverified.getId()
                );

        assertThat(documentRepository
                .findByGroomingClientIdAndExpirationDateGreaterThanEqualOrderByExpirationDateDesc(
                        client.getId(),
                        today
                ))
                .extracting(GroomingDocument::getId)
                .containsExactly(
                        unverified.getId(),
                        current.getId(),
                        expiresToday.getId()
                );

        assertThat(documentRepository
                .findByGroomingClientIdAndExpirationDateBeforeOrderByExpirationDateAsc(
                        client.getId(),
                        today
                ))
                .extracting(GroomingDocument::getId)
                .containsExactly(expired.getId());

        assertThat(documentRepository
                .findByGroomingClientIdAndVerifiedAtIsNullOrderByCreatedAtDesc(
                        client.getId()
                ))
                .extracting(GroomingDocument::getId)
                .containsExactly(unverified.getId());

        GroomingDocument savedDocument = documentRepository
                .findById(current.getId())
                .orElseThrow();

        assertThat(savedDocument.getVerifiedAt())
                .isNotNull();

        assertThat(savedDocument.getVerifiedBy().getId())
                .isEqualTo(groomer.getId());

        assertThat(savedDocument.getGroomingClient().getId())
                .isEqualTo(client.getId());

        assertThat(savedDocument.getGroomingRequest().getId())
                .isEqualTo(request.getId());
    }

    // --------------------------------------------------
    // TEST 6: Internal grooming client notes
    // --------------------------------------------------

    @Test
    void persistsClientNotesWithTheirAuthorAndOwner() {

        User groomer = createUser(
                "notes-groomer@test.local",
                "Test Groomer",
                "GROOMER"
        );

        GroomingClient client = createClient(
                "Notes Customer",
                "notes@test.local",
                null
        );

        GroomingClient otherClient = createClient(
                "Other Notes Customer",
                "other-notes@test.local",
                null
        );

        GroomingClientNote first = createNote(
                client,
                groomer,
                "Dog is nervous during nail trimming."
        );

        GroomingClientNote second = createNote(
                client,
                groomer,
                "Customer prefers morning appointments."
        );

        createNote(
                otherClient,
                groomer,
                "Separate customer note."
        );

        flushAndClear();

        assertThat(noteRepository
                .findByGroomingClientIdOrderByCreatedAtDesc(
                        client.getId()
                ))
                .extracting(GroomingClientNote::getId)
                .containsExactlyInAnyOrder(
                        first.getId(),
                        second.getId()
                );

        GroomingClientNote savedNote = noteRepository
                .findById(first.getId())
                .orElseThrow();

        assertThat(savedNote.getNote())
                .isEqualTo(
                        "Dog is nervous during nail trimming."
                );

        assertThat(savedNote.getCreatedBy().getId())
                .isEqualTo(groomer.getId());

        assertThat(savedNote.getGroomingClient().getId())
                .isEqualTo(client.getId());

        assertThat(savedNote.getCreatedAt())
                .isNotNull();
    }

    // --------------------------------------------------
    // Test helpers
    // --------------------------------------------------

    private User createUser(
            String email,
            String fullName,
            String role
    ) {

        User user = new User();

        user.setUsername(email);
        user.setFullName(fullName);
        user.setPassword("{noop}test-password");
        user.setRole(role);
        user.setEnabled(true);

        return userRepository.save(user);
    }

    private GroomingClient createClient(
            String fullName,
            String email,
            User user
    ) {

        GroomingClient client = new GroomingClient();

        client.setFullName(fullName);
        client.setEmail(email);
        client.setPhone("2065551234");
        client.setUser(user);

        return clientRepository.save(client);
    }

    private GroomingRequest createRequest(
            GroomingClient client,
            String dogName,
            GroomingRequestStatus status,
            LocalDate appointmentDate,
            LocalTime appointmentTime
    ) {

        GroomingRequest request = new GroomingRequest();

        request.setGroomingClient(client);
        request.setClientName(client.getFullName());
        request.setClientEmail(client.getEmail());
        request.setClientPhone(client.getPhone());
        request.setDogName(dogName);

        request.setWeightRange(
                GroomingWeightRange.LBS_75_100
        );

        request.setCoatType(
                GroomingCoatType.FLUFFY_LONG
        );

        request.setMuzzleRequired(false);
        request.setStatus(status);
        request.setAppointmentDate(appointmentDate);
        request.setAppointmentTime(appointmentTime);

        return requestRepository.save(request);
    }

    private GroomingServiceItem createServiceItem(
            GroomingRequest request,
            String serviceCode,
            String serviceName,
            GroomingPricingStage stage,
            String minimumPrice,
            String maximumPrice
    ) {

        GroomingServiceItem item = new GroomingServiceItem();

        item.setGroomingRequest(request);
        item.setServiceCode(serviceCode);
        item.setServiceName(serviceName);
        item.setPricingStage(stage);

        item.setMinimumPrice(
                new BigDecimal(minimumPrice)
        );

        item.setMaximumPrice(
                new BigDecimal(maximumPrice)
        );

        return serviceItemRepository.save(item);
    }

    private GroomingDocument createDocument(
            GroomingClient client,
            GroomingRequest request,
            String filename,
            LocalDate expirationDate,
            User verifiedBy
    ) {

        GroomingDocument document = new GroomingDocument();

        document.setGroomingClient(client);
        document.setGroomingRequest(request);
        document.setFileName(filename);
        document.setFileType("application/pdf");
        document.setFilePath(
                "/test/grooming/" + client.getId() + "/" + filename
        );
        document.setSizeBytes(1024L);
        document.setExpirationDate(expirationDate);

        if (verifiedBy != null) {
            document.setVerifiedBy(verifiedBy);
            document.setVerifiedAt(Instant.now());
        }

        return documentRepository.save(document);
    }

    private GroomingClientNote createNote(
            GroomingClient client,
            User author,
            String text
    ) {

        GroomingClientNote note = new GroomingClientNote();

        note.setGroomingClient(client);
        note.setCreatedBy(author);
        note.setNote(text);

        return noteRepository.save(note);
    }

    private void flushAndClear() {
        entityManager.flush();
        entityManager.clear();
    }
}