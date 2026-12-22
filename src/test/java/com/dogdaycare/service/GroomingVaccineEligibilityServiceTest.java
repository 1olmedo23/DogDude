package com.dogdaycare.service;

import com.dogdaycare.dto.GroomingRequestForm;
import com.dogdaycare.model.GroomingDocument;
import com.dogdaycare.repository.GroomingDocumentRepository;
import com.dogdaycare.service
        .GroomingCustomerIdentificationService.CustomerMatch;
import com.dogdaycare.service
        .GroomingCustomerIdentificationService.MatchType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockMultipartFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.Mockito.*;

class GroomingVaccineEligibilityServiceTest {

    private static final LocalDate TODAY =
            LocalDate.of(2026, 12, 20);

    private static final Long CLIENT_ID = 42L;

    @TempDir
    Path uploadDirectory;

    private GroomingDocumentRepository documentRepository;

    private GroomingVaccineEligibilityService service;

    @BeforeEach
    void setup() {

        documentRepository =
                mock(GroomingDocumentRepository.class);

        GroomingDocumentService documentService =
                new GroomingDocumentService(
                        uploadDirectory.toString()
                );

        Clock businessClock = Clock.fixed(
                Instant.parse("2026-12-21T07:30:00Z"),
                ZoneId.of("America/Los_Angeles")
        );

        service = new GroomingVaccineEligibilityService(
                documentRepository,
                documentService,
                businessClock
        );
    }

    // --------------------------------------------------
    // TEST 1: Approved daycare customers do not
    // require a vaccine upload.
    // --------------------------------------------------

    @Test
    void exemptsApprovedDaycareCustomers() {

        CustomerMatch authenticated = new CustomerMatch(
                MatchType.AUTHENTICATED_DAYCARE,
                115L,
                null
        );

        CustomerMatch publicMatch = new CustomerMatch(
                MatchType.APPROVED_DAYCARE_CANDIDATE,
                115L,
                null
        );

        assertThat(service.requiresNewUpload(authenticated))
                .isFalse();

        assertThat(service.requiresNewUpload(publicMatch))
                .isFalse();

        assertThatCode(() ->
                service.validateSubmission(
                        authenticated,
                        new GroomingRequestForm()
                )
        ).doesNotThrowAnyException();

        assertThatCode(() ->
                service.validateSubmission(
                        publicMatch,
                        new GroomingRequestForm()
                )
        ).doesNotThrowAnyException();

        verifyNoInteractions(documentRepository);
    }

    // --------------------------------------------------
    // TEST 2: New and ambiguous customers
    // require an upload.
    // --------------------------------------------------

    @Test
    void requiresUploadForNewAndAmbiguousCustomers() {

        CustomerMatch newCustomer = new CustomerMatch(
                MatchType.NEW_GROOMING,
                null,
                null
        );

        CustomerMatch ambiguous = new CustomerMatch(
                MatchType.AMBIGUOUS,
                null,
                null
        );

        assertThat(service.requiresNewUpload(newCustomer))
                .isTrue();

        assertThat(service.requiresNewUpload(ambiguous))
                .isTrue();

        verifyNoInteractions(documentRepository);
    }

    // --------------------------------------------------
    // TEST 3: Returning customer with an available
    // vaccine record expiring today.
    // --------------------------------------------------

    @Test
    void exemptsReturningCustomerWithAvailableRecord()
            throws IOException {

        Path file = createStoredFile("vaccine.pdf");

        GroomingDocument document =
                createDocument(file, TODAY);

        stubAvailableRecords(List.of(document));

        // No groomer verification was performed.

        assertThat(document.getVerifiedAt()).isNull();
        assertThat(document.getVerifiedBy()).isNull();

        assertThat(
                service.requiresNewUpload(returningCustomer())
        ).isFalse();

        verify(documentRepository)
                .findByGroomingClientIdAndExpirationDateGreaterThanEqualOrderByExpirationDateDesc(
                        CLIENT_ID,
                        TODAY
                );
    }

    // --------------------------------------------------
    // TEST 4: No non-expired vaccine record.
    // --------------------------------------------------

    @Test
    void requiresUploadWhenNoNonExpiredRecordExists() {

        stubAvailableRecords(List.of());

        assertThat(
                service.requiresNewUpload(returningCustomer())
        ).isTrue();

        verify(documentRepository)
                .findByGroomingClientIdAndExpirationDateGreaterThanEqualOrderByExpirationDateDesc(
                        CLIENT_ID,
                        TODAY
                );
    }

    // --------------------------------------------------
    // TEST 5: Database record exists but file is missing.
    // --------------------------------------------------

    @Test
    void requiresUploadWhenPhysicalDocumentIsMissing() {

        Path missingFile = uploadDirectory
                .resolve("grooming")
                .resolve("missing.pdf");

        GroomingDocument document = createDocument(
                missingFile,
                TODAY.plusMonths(6)
        );

        stubAvailableRecords(List.of(document));

        assertThat(
                service.requiresNewUpload(returningCustomer())
        ).isTrue();
    }

    // --------------------------------------------------
    // TEST 6: File outside the grooming directory
    // does not qualify.
    // --------------------------------------------------

    @Test
    void rejectsDocumentsOutsideGroomingDirectory()
            throws IOException {

        Path outsideFile = uploadDirectory
                .resolve("outside.pdf");

        Files.writeString(
                outsideFile,
                "Test document"
        );

        GroomingDocument document = createDocument(
                outsideFile,
                TODAY.plusMonths(6)
        );

        stubAvailableRecords(List.of(document));

        assertThat(
                service.requiresNewUpload(returningCustomer())
        ).isTrue();
    }

    // --------------------------------------------------
    // TEST 7: Missing required upload prevents submission.
    // --------------------------------------------------

    @Test
    void rejectsSubmissionWithoutRequiredUpload() {

        CustomerMatch newCustomer = new CustomerMatch(
                MatchType.NEW_GROOMING,
                null,
                null
        );

        GroomingRequestForm form =
                new GroomingRequestForm();

        assertThatThrownBy(() ->
                service.validateSubmission(newCustomer, form)
        )
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining(
                        "Please upload a current vaccine record"
                );
    }

    // --------------------------------------------------
    // TEST 8: Missing or expired date is rejected
    // when a new record is uploaded.
    // --------------------------------------------------

    @Test
    void rejectsMissingOrExpiredUploadDate() {

        CustomerMatch newCustomer = new CustomerMatch(
                MatchType.NEW_GROOMING,
                null,
                null
        );

        GroomingRequestForm form =
                new GroomingRequestForm();

        form.setVaccineRecord(mockVaccineFile());

        assertThatThrownBy(() ->
                service.validateSubmission(newCustomer, form)
        )
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("expiration date");

        form.setVaccineExpirationDate(
                TODAY.minusDays(1)
        );

        assertThatThrownBy(() ->
                service.validateSubmission(newCustomer, form)
        )
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("has not expired");
    }

    // --------------------------------------------------
    // TEST 9: Newly uploaded record with a current
    // expiration date satisfies eligibility.
    // --------------------------------------------------

    @Test
    void acceptsUploadWithCurrentExpirationDate() {

        CustomerMatch newCustomer = new CustomerMatch(
                MatchType.NEW_GROOMING,
                null,
                null
        );

        GroomingRequestForm form =
                new GroomingRequestForm();

        form.setVaccineRecord(mockVaccineFile());
        form.setVaccineExpirationDate(TODAY);

        assertThatCode(() ->
                service.validateSubmission(newCustomer, form)
        ).doesNotThrowAnyException();

        form.setVaccineExpirationDate(
                TODAY.plusMonths(6)
        );

        assertThatCode(() ->
                service.validateSubmission(newCustomer, form)
        ).doesNotThrowAnyException();
    }

    // --------------------------------------------------
    // Helpers
    // --------------------------------------------------

    private CustomerMatch returningCustomer() {

        return new CustomerMatch(
                MatchType.RETURNING_GROOMING_CANDIDATE,
                null,
                CLIENT_ID
        );
    }

    private Path createStoredFile(String filename)
            throws IOException {

        Path groomingDirectory = Files.createDirectories(
                uploadDirectory.resolve("grooming")
        );

        return Files.writeString(
                groomingDirectory.resolve(filename),
                "Test vaccine document"
        );
    }

    private GroomingDocument createDocument(
            Path path,
            LocalDate expirationDate
    ) {

        GroomingDocument document = new GroomingDocument();

        document.setFileName(
                path.getFileName().toString()
        );

        document.setFilePath(
                path.toAbsolutePath().toString()
        );

        document.setFileType("application/pdf");
        document.setExpirationDate(expirationDate);

        return document;
    }

    private void stubAvailableRecords(
            List<GroomingDocument> documents
    ) {

        when(documentRepository
                .findByGroomingClientIdAndExpirationDateGreaterThanEqualOrderByExpirationDateDesc(
                        CLIENT_ID,
                        TODAY
                ))
                .thenReturn(documents);
    }

    private MockMultipartFile mockVaccineFile() {

        return new MockMultipartFile(
                "vaccineRecord",
                "vaccine.pdf",
                "application/pdf",
                "Test vaccine document".getBytes(
                        java.nio.charset.StandardCharsets.UTF_8
                )
        );
    }
}