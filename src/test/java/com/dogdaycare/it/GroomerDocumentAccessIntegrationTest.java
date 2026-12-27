package com.dogdaycare.it;

import com.dogdaycare.model.*;
import com.dogdaycare.repository.*;
import com.dogdaycare.service.GroomingDocumentService;
import com.dogdaycare.service.UploadService;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.hamcrest.Matchers.not;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;

import org.springframework.mock.web.MockMultipartFile;

import org.springframework.security.test.context.support.WithMockUser;

import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;

import static org.hamcrest.Matchers.containsString;

import static org.springframework.test.web.servlet.request
        .MockMvcRequestBuilders.get;

import static org.springframework.test.web.servlet.result
        .MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class GroomerDocumentAccessIntegrationTest {

    @TempDir
    static Path temporaryDirectory;

    @DynamicPropertySource
    static void configureUploadStorage(
            DynamicPropertyRegistry registry
    ) {

        registry.add(
                "file.upload-dir",
                () -> temporaryDirectory
                        .resolve("uploads")
                        .toString()
        );
    }

    @Autowired
    private MockMvc mvc;

    @Autowired
    private GroomingClientRepository clientRepository;

    @Autowired
    private GroomingRequestRepository requestRepository;

    @Autowired
    private GroomingDocumentRepository documentRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private FileRepository fileRepository;

    @Autowired
    private GroomingDocumentService documentService;

    @Autowired
    private UploadService uploadService;

    private static final byte[] PDF_BYTES =
            "%PDF-1.4\nTest document\n%%EOF"
                    .getBytes(StandardCharsets.US_ASCII);

    private GroomingRequest groomingRequest;

    private GroomingRequest returningRequest;

    private GroomingRequest daycareRequest;

    private GroomingDocument groomingDocument;

    private UploadedFile daycareDocument;

    private UploadedFile otherDaycareDocument;

    private User daycareUser;

    // ==========================================
    // Test data
    // ==========================================

    @BeforeEach
    void setup() throws Exception {

        GroomingClient groomingClient =
                createClient(
                        "grooming-document@example.test",
                        null
                );

        groomingRequest = createRequest(
                groomingClient,
                "Buddy"
        );

        returningRequest = createRequest(
                groomingClient,
                "Buddy"
        );

        groomingDocument = createGroomingDocument(
                groomingClient,
                groomingRequest
        );

        daycareUser = createUser(
                "daycare-document@example.test"
        );

        GroomingClient daycareClient =
                createClient(
                        daycareUser.getUsername(),
                        daycareUser
                );

        daycareRequest = createRequest(
                daycareClient,
                "Rocky"
        );

        daycareDocument = uploadService.storeForUser(
                daycareUser,
                pdfUpload(),
                "Vaccine record",
                LocalDate.of(2027, 12, 31)
        );

        User otherUser = createUser(
                "other-document@example.test"
        );

        otherDaycareDocument = uploadService.storeForUser(
                otherUser,
                pdfUpload(),
                "Other customer's vaccine record",
                LocalDate.of(2027, 12, 31)
        );
    }

    private User createUser(String email) {

        User user = new User();

        user.setUsername(email);
        user.setFullName("Document Test Customer");
        user.setPassword("{noop}test");
        user.setRole("CUSTOMER");
        user.setEnabled(true);

        return userRepository.save(user);
    }

    private GroomingClient createClient(
            String email,
            User user
    ) {

        GroomingClient client = new GroomingClient();

        client.setUser(user);
        client.setFullName("Document Test Customer");
        client.setEmail(email);
        client.setPhone("2065550123");

        return clientRepository.save(client);
    }

    private GroomingRequest createRequest(
            GroomingClient client,
            String dogName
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

        return requestRepository.save(request);
    }

    private MockMultipartFile pdfUpload() {

        return new MockMultipartFile(
                "file",
                "test-vaccine.pdf",
                "application/pdf",
                PDF_BYTES
        );
    }

    private GroomingDocument createGroomingDocument(
            GroomingClient client,
            GroomingRequest request
    ) throws Exception {

        var stored = documentService.storeDocument(
                pdfUpload()
        );

        GroomingDocument document = new GroomingDocument();

        document.setGroomingClient(client);
        document.setGroomingRequest(request);
        document.setFileName(stored.fileName());
        document.setFilePath(stored.filePath());
        document.setFileType(stored.fileType());
        document.setSizeBytes(stored.sizeBytes());

        document.setExpirationDate(
                LocalDate.of(2027, 12, 31)
        );

        return documentRepository.save(document);
    }

    // ==========================================
    // Authorized document access
    // ==========================================

    @Test
    @WithMockUser(roles = "GROOMER")
    void groomerCanOpenAssociatedGroomingDocument()
            throws Exception {

        mvc.perform(get(
                        "/groomer/requests/{requestId}/documents/grooming/{documentId}",
                        groomingRequest.getId(),
                        groomingDocument.getId()
                ))
                .andExpect(status().isOk())
                .andExpect(content().contentType("application/pdf"))
                .andExpect(content().bytes(PDF_BYTES))
                .andExpect(header().string(
                        "Content-Disposition",
                        containsString("inline")
                ))
                .andExpect(header().string(
                        "Cache-Control",
                        containsString("no-store")
                ));
    }

    @Test
    @WithMockUser(roles = "GROOMER")
    void returningRequestCanOpenPreviousDocument()
            throws Exception {

        mvc.perform(get(
                        "/groomer/requests/{requestId}/documents/grooming/{documentId}",
                        returningRequest.getId(),
                        groomingDocument.getId()
                ))
                .andExpect(status().isOk())
                .andExpect(content().bytes(PDF_BYTES));
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void adminCanOpenAssociatedDaycareDocument()
            throws Exception {

        mvc.perform(get(
                        "/groomer/requests/{requestId}/documents/daycare/{documentId}",
                        daycareRequest.getId(),
                        daycareDocument.getId()
                ))
                .andExpect(status().isOk())
                .andExpect(content().contentType("application/pdf"))
                .andExpect(content().bytes(PDF_BYTES));
    }

    // ==========================================
    // Document ownership restrictions
    // ==========================================

    @Test
    @WithMockUser(roles = "GROOMER")
    void unrelatedGroomingDocumentIsNotAccessible()
            throws Exception {

        mvc.perform(get(
                        "/groomer/requests/{requestId}/documents/grooming/{documentId}",
                        daycareRequest.getId(),
                        groomingDocument.getId()
                ))
                .andExpect(status().isNotFound());
    }

    @Test
    @WithMockUser(roles = "GROOMER")
    void unrelatedDaycareDocumentIsNotAccessible()
            throws Exception {

        mvc.perform(get(
                        "/groomer/requests/{requestId}/documents/daycare/{documentId}",
                        daycareRequest.getId(),
                        otherDaycareDocument.getId()
                ))
                .andExpect(status().isNotFound());
    }

    @Test
    @WithMockUser(roles = "GROOMER")
    void groomingOnlyRequestCannotAccessDaycareDocument()
            throws Exception {

        mvc.perform(get(
                        "/groomer/requests/{requestId}/documents/daycare/{documentId}",
                        groomingRequest.getId(),
                        daycareDocument.getId()
                ))
                .andExpect(status().isNotFound());
    }

    // ==========================================
    // Role restrictions
    // ==========================================

    @Test
    @WithMockUser(roles = "CUSTOMER")
    void customerCannotAccessGroomerDocumentEndpoint()
            throws Exception {

        mvc.perform(get(
                        "/groomer/requests/{requestId}/documents/grooming/{documentId}",
                        groomingRequest.getId(),
                        groomingDocument.getId()
                ))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(roles = "EMPLOYEE")
    void employeeCannotAccessGroomerDocumentEndpoint()
            throws Exception {

        mvc.perform(get(
                        "/groomer/requests/{requestId}/documents/grooming/{documentId}",
                        groomingRequest.getId(),
                        groomingDocument.getId()
                ))
                .andExpect(status().isForbidden());
    }

    @Test
    void anonymousCannotAccessGroomerDocumentEndpoint()
            throws Exception {

        mvc.perform(get(
                        "/groomer/requests/{requestId}/documents/grooming/{documentId}",
                        groomingRequest.getId(),
                        groomingDocument.getId()
                ))
                .andExpect(status().is3xxRedirection());
    }

    // ==========================================
    // Missing files and unsafe paths
    // ==========================================

    @Test
    @WithMockUser(roles = "GROOMER")
    void missingPhysicalDocumentReturnsNotFound()
            throws Exception {

        Files.delete(
                Path.of(groomingDocument.getFilePath())
        );

        mvc.perform(get(
                        "/groomer/requests/{requestId}/documents/grooming/{documentId}",
                        groomingRequest.getId(),
                        groomingDocument.getId()
                ))
                .andExpect(status().isNotFound());
    }

    @Test
    @WithMockUser(roles = "GROOMER")
    void daycareDocumentOutsideUploadDirectoryIsRejected()
            throws Exception {

        Path outsideFile = temporaryDirectory
                .resolve("outside-document.pdf");

        Files.write(outsideFile, PDF_BYTES);

        daycareDocument.setFilePath(
                outsideFile.toAbsolutePath().toString()
        );

        fileRepository.saveAndFlush(daycareDocument);

        mvc.perform(get(
                        "/groomer/requests/{requestId}/documents/daycare/{documentId}",
                        daycareRequest.getId(),
                        daycareDocument.getId()
                ))
                .andExpect(status().isNotFound());
    }

    // ==========================================
    // Unrecognized file content
    // ==========================================

    @Test
    @WithMockUser(roles = "GROOMER")
    void legacyHtmlDocumentIsNotRenderedInline()
            throws Exception {

        UploadedFile htmlDocument = uploadService.storeForUser(
                daycareUser,
                new MockMultipartFile(
                        "file",
                        "test-document.html",
                        "text/html",
                        "<html>Test document</html>"
                                .getBytes(StandardCharsets.UTF_8)
                ),
                "Legacy upload",
                null
        );

        mvc.perform(get(
                        "/groomer/requests/{requestId}/documents/daycare/{documentId}",
                        daycareRequest.getId(),
                        htmlDocument.getId()
                ))
                .andExpect(status().isOk())
                .andExpect(content().contentType(
                        "application/octet-stream"
                ))
                .andExpect(header().string(
                        "Content-Disposition",
                        containsString("attachment")
                ))
                .andExpect(header().string(
                        "X-Content-Type-Options",
                        "nosniff"
                ));
    }

    @Test
    @WithMockUser(roles = "GROOMER")
    void dashboardDisplaysAssociatedDocumentLinks()
            throws Exception {

        String groomingLink =
                "/groomer/requests/"
                        + groomingRequest.getId()
                        + "/documents/grooming/"
                        + groomingDocument.getId();

        String returningLink =
                "/groomer/requests/"
                        + returningRequest.getId()
                        + "/documents/grooming/"
                        + groomingDocument.getId();

        String daycareLink =
                "/groomer/requests/"
                        + daycareRequest.getId()
                        + "/documents/daycare/"
                        + daycareDocument.getId();

        String unrelatedLink =
                "/groomer/requests/"
                        + daycareRequest.getId()
                        + "/documents/daycare/"
                        + otherDaycareDocument.getId();

        mvc.perform(get("/groomer"))
                .andExpect(status().isOk())
                .andExpect(view().name("groomer"))
                .andExpect(content().string(
                        containsString(groomingLink)
                ))
                .andExpect(content().string(
                        containsString(returningLink)
                ))
                .andExpect(content().string(
                        containsString(daycareLink)
                ))
                .andExpect(content().string(
                        not(containsString(
                                "href=\"" + unrelatedLink + "\""
                        ))
                ))
                .andExpect(content().string(
                        containsString("Grooming upload")
                ))
                .andExpect(content().string(
                        containsString("Existing customer upload")
                ))
                .andExpect(content().string(
                        not(containsString(
                                groomingDocument.getFilePath()
                        ))
                ));
    }

    @Test
    @WithMockUser(roles = "GROOMER")
    void dashboardHandlesMissingFilesAndUnknownExpiration()
            throws Exception {

        Files.delete(
                Path.of(groomingDocument.getFilePath())
        );

        daycareDocument.setExpirationDate(null);

        fileRepository.saveAndFlush(daycareDocument);

        String missingDocumentLink =
                "/groomer/requests/"
                        + groomingRequest.getId()
                        + "/documents/grooming/"
                        + groomingDocument.getId();

        mvc.perform(get("/groomer"))
                .andExpect(status().isOk())
                .andExpect(content().string(
                        containsString("File unavailable")
                ))
                .andExpect(content().string(
                        containsString("Expiration unknown")
                ))
                .andExpect(content().string(
                        not(containsString(
                                "href=\"" + missingDocumentLink + "\""
                        ))
                ));
    }
}