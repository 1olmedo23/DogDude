package com.dogdaycare.service;

import com.dogdaycare.model.GroomingDocument;
import com.dogdaycare.model.UploadedFile;

import com.dogdaycare.repository.FileRepository;
import com.dogdaycare.repository.GroomingDocumentRepository;
import com.dogdaycare.repository.GroomingRequestRepository;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.dogdaycare.model.GroomingClient;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;
import java.util.Optional;

@Service
@Transactional(readOnly = true)
@PreAuthorize("hasAnyRole('GROOMER', 'ADMIN')")
public class GroomerDocumentAccessService {

    private final GroomingRequestRepository requestRepository;

    private final GroomingDocumentRepository documentRepository;

    private final FileRepository fileRepository;

    private final GroomingDocumentService documentService;

    private final Path uploadRoot;

    private final Clock businessClock;

    public GroomerDocumentAccessService(
            GroomingRequestRepository requestRepository,
            GroomingDocumentRepository documentRepository,
            FileRepository fileRepository,
            GroomingDocumentService documentService,
            Clock businessClock,
            @Value("${file.upload-dir}") String uploadDir
    ) {

        this.requestRepository = requestRepository;
        this.documentRepository = documentRepository;
        this.fileRepository = fileRepository;
        this.documentService = documentService;
        this.businessClock = businessClock;

        this.uploadRoot = Path.of(uploadDir)
                .toAbsolutePath()
                .normalize();
    }

    // ==========================================
// List documents associated with a client
// ==========================================

    public List<DocumentView> listForClient(
            GroomingClient client
    ) {

        List<DocumentView> documents = new ArrayList<>();

        // Documents uploaded through grooming intake.

        for (GroomingDocument document :
                documentRepository
                        .findByGroomingClientIdOrderByCreatedAtDesc(
                                client.getId()
                        )) {

            documents.add(
                    createDocumentView(
                            document.getId(),
                            "grooming",
                            "Grooming upload",
                            document.getFileName(),
                            null,
                            document.getExpirationDate(),
                            document.getCreatedAt(),
                            documentService
                                    .resolveAvailablePath(document)
                                    .isPresent()
                    )
            );
        }

        // Existing uploads for linked daycare customers.

        if (client.getUser() != null) {

            for (UploadedFile document :
                    fileRepository
                            .findByUserIdOrderByCreatedAtDesc(
                                    client.getUser().getId()
                            )) {

                documents.add(
                        createDocumentView(
                                document.getId(),
                                "daycare",
                                "Existing customer upload",
                                document.getFileName(),
                                document.getDisplayName(),
                                document.getExpirationDate(),
                                document.getCreatedAt(),
                                resolveDaycarePath(
                                        document.getFilePath()
                                ).isPresent()
                        )
                );
            }
        }

        return List.copyOf(documents);
    }

    // ==========================================
// Convert document metadata for dashboard
// ==========================================

    private DocumentView createDocumentView(
            Long id,
            String source,
            String sourceLabel,
            String filename,
            String displayName,
            LocalDate expirationDate,
            Instant createdAt,
            boolean available
    ) {

        DateTimeFormatter dateFormatter =
                DateTimeFormatter.ofPattern(
                        "MMM d, yyyy",
                        Locale.US
                );

        String expirationLabel =
                expirationDate == null
                        ? "Not provided"
                        : expirationDate.format(dateFormatter);

        String expirationStatus;

        if (expirationDate == null) {

            expirationStatus = "Unknown";

        } else if (
                expirationDate.isBefore(
                        LocalDate.now(businessClock)
                )
        ) {

            expirationStatus = "Expired";

        } else {

            expirationStatus = "Current";
        }

        String uploadedAt = createdAt == null
                ? "Unknown"
                : dateFormatter
                .withZone(businessClock.getZone())
                .format(createdAt);

        return new DocumentView(
                id,
                source,
                sourceLabel,
                filename,
                displayName,
                expirationLabel,
                expirationStatus,
                uploadedAt,
                available
        );
    }

    // ==========================================
    // Resolve document for a grooming request
    // ==========================================

    public Optional<DocumentDownload> resolveDocument(
            Long requestId,
            String source,
            Long documentId
    ) {

        var request = requestRepository
                .findById(requestId)
                .orElse(null);

        if (request == null) {
            return Optional.empty();
        }

        var client = request.getGroomingClient();

        return switch (source) {

            case "grooming" -> resolveGroomingDocument(
                    client.getId(),
                    documentId
            );

            case "daycare" -> {

                if (client.getUser() == null) {
                    yield Optional.empty();
                }

                yield resolveDaycareDocument(
                        client.getUser().getId(),
                        documentId
                );
            }

            default -> Optional.empty();
        };
    }

    // ==========================================
    // Grooming document ownership
    // ==========================================

    private Optional<DocumentDownload> resolveGroomingDocument(
            Long groomingClientId,
            Long documentId
    ) {

        GroomingDocument document = documentRepository
                .findById(documentId)
                .orElse(null);

        if (document == null) {
            return Optional.empty();
        }

        if (!Objects.equals(
                document.getGroomingClient().getId(),
                groomingClientId
        )) {

            return Optional.empty();
        }

        return documentService
                .resolveAvailablePath(document)
                .flatMap(path -> createDownload(
                        path,
                        document.getFileName()
                ));
    }

    // ==========================================
    // Existing daycare document ownership
    // ==========================================

    private Optional<DocumentDownload> resolveDaycareDocument(
            Long userId,
            Long documentId
    ) {

        UploadedFile document = fileRepository
                .findById(documentId)
                .orElse(null);

        if (document == null || document.getUser() == null) {
            return Optional.empty();
        }

        if (!Objects.equals(
                document.getUser().getId(),
                userId
        )) {

            return Optional.empty();
        }

        return resolveDaycarePath(document.getFilePath())
                .flatMap(path -> createDownload(
                        path,
                        document.getFileName()
                ));
    }

    // ==========================================
    // Validate legacy upload paths
    // ==========================================

    private Optional<Path> resolveDaycarePath(
            String storedPath
    ) {

        if (storedPath == null || storedPath.isBlank()) {

            return Optional.empty();
        }

        try {

            Path path = Path.of(storedPath);

            if (!path.isAbsolute()) {
                return Optional.empty();
            }

            path = path.normalize();

            if (!path.startsWith(uploadRoot)) {

                return Optional.empty();
            }

            // Grooming documents must use their own
            // document ownership and storage checks.

            if (path.startsWith(uploadRoot.resolve("grooming"))) {

                return Optional.empty();
            }

            Path realRoot = uploadRoot.toRealPath();

            Path realPath = path.toRealPath();

            // Reject paths outside storage and unexpected
            // symbolic-link redirections.

            Path expectedRealPath = realRoot.resolve(
                    uploadRoot.relativize(path)
            ).normalize();

            if (!realPath.startsWith(realRoot)
                    || !realPath.equals(expectedRealPath)
                    || !Files.isRegularFile(realPath)
                    || !Files.isReadable(realPath)
                    || Files.size(realPath) == 0) {

                return Optional.empty();
            }

            return Optional.of(realPath);

        } catch (
                IOException
                | IllegalArgumentException
                | SecurityException exception
        ) {

            return Optional.empty();
        }
    }

    // ==========================================
    // Prepare document response
    // ==========================================

    private Optional<DocumentDownload> createDownload(
            Path path,
            String originalFilename
    ) {

        try {

            MediaType mediaType = detectContentType(path);

            boolean inline =
                    !MediaType.APPLICATION_OCTET_STREAM
                            .equals(mediaType);

            return Optional.of(
                    new DocumentDownload(
                            path,
                            safeFilename(originalFilename),
                            mediaType,
                            Files.size(path),
                            inline
                    )
            );

        } catch (IOException | SecurityException exception) {

            return Optional.empty();
        }
    }

    // ==========================================
    // Recognize supported inline document types
    // ==========================================

    private MediaType detectContentType(
            Path path
    ) throws IOException {

        byte[] header;

        try (InputStream input = Files.newInputStream(path)) {

            header = input.readNBytes(8);
        }

        if (startsWith(
                header,
                "%PDF-".getBytes(StandardCharsets.US_ASCII)
        )) {

            return MediaType.APPLICATION_PDF;
        }

        if (startsWith(
                header,
                new byte[]{
                        (byte) 0xFF,
                        (byte) 0xD8,
                        (byte) 0xFF
                }
        )) {

            return MediaType.IMAGE_JPEG;
        }

        if (startsWith(
                header,
                new byte[]{
                        (byte) 0x89,
                        0x50,
                        0x4E,
                        0x47,
                        0x0D,
                        0x0A,
                        0x1A,
                        0x0A
                }
        )) {

            return MediaType.IMAGE_PNG;
        }

        // HEIC, HEIF and other legacy formats
        // are returned as downloads.

        return MediaType.APPLICATION_OCTET_STREAM;
    }

    private boolean startsWith(
            byte[] actual,
            byte[] expected
    ) {

        if (actual.length < expected.length) {
            return false;
        }

        for (int i = 0; i < expected.length; i++) {

            if (actual[i] != expected[i]) {
                return false;
            }
        }

        return true;
    }

    // ==========================================
    // Safe response filename
    // ==========================================

    private String safeFilename(String filename) {

        if (filename == null || filename.isBlank()) {

            return "document";
        }

        String safeName = filename
                .replaceAll("[^A-Za-z0-9._ -]", "_")
                .trim();

        if (safeName.isBlank()
                || safeName.equals(".")
                || safeName.equals("..")) {

            return "document";
        }

        return safeName;
    }

    // ==========================================
    // Internal document response
    // ==========================================

    public record DocumentDownload(
            Path path,
            String filename,
            MediaType mediaType,
            long sizeBytes,
            boolean inline
    ) {
    }

    public record DocumentView(
            Long id,
            String source,
            String sourceLabel,
            String filename,
            String displayName,
            String expirationLabel,
            String expirationStatus,
            String uploadedAt,
            boolean available
    ) {
    }
}