package com.dogdaycare.service;

import com.dogdaycare.model.GroomingDocument;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.nio.ByteBuffer;
import java.util.HashSet;
import java.util.Set;

@Service
public class GroomingDocumentService {

    public static final long MAX_UPLOAD_SIZE_BYTES =
            20L * 1024 * 1024;

    private final Path uploadRoot;
    private final Path groomingDirectory;

    public GroomingDocumentService(
            @Value("${file.upload-dir}") String uploadDir
    ) {

        this.uploadRoot = Path.of(uploadDir)
                .toAbsolutePath()
                .normalize();

        this.groomingDirectory = uploadRoot
                .resolve("grooming")
                .normalize();
    }

    // --------------------------------------------------
    // Metadata returned after successfully storing a file.
    // --------------------------------------------------

    public record StoredDocument(
            String fileName,
            String filePath,
            String fileType,
            long sizeBytes
    ) {
    }
    // --------------------------------------------------
// Expected vaccine document validation failure.
// --------------------------------------------------

    public static class InvalidDocumentException
            extends IllegalArgumentException {

        public InvalidDocumentException(String message) {
            super(message);
        }
    }

    // --------------------------------------------------
    // Supported file formats.
    // --------------------------------------------------

    private enum FileFormat {

        PDF("pdf", "application/pdf"),

        JPEG("jpg", "image/jpeg"),

        PNG("png", "image/png"),

        HEIC("heic", "image/heic"),

        HEIF("heif", "image/heif");

        private final String extension;
        private final String contentType;

        FileFormat(
                String extension,
                String contentType
        ) {
            this.extension = extension;
            this.contentType = contentType;
        }
    }

    // --------------------------------------------------
    // Store a newly uploaded grooming document.
    // --------------------------------------------------

    public StoredDocument storeDocument(
            MultipartFile file
    ) throws IOException {

        validateFileSize(file);

        String originalFilename =
                validateOriginalFilename(
                        file.getOriginalFilename()
                );

        FileFormat format =
                determineFileFormat(originalFilename);

        validateDeclaredContentType(
                file.getContentType(),
                format
        );

        Path realDirectory =
                createAndResolveGroomingDirectory();

        // Temporary file until validation is complete.

        Path temporaryFile = Files.createTempFile(
                realDirectory,
                "grooming-upload-",
                ".tmp"
        );

        try {

            long actualSize = copyWithSizeLimit(
                    file,
                    temporaryFile
            );

            validateFileSignature(
                    temporaryFile,
                    format
            );

            String storedFilename =
                    UUID.randomUUID()
                            + "."
                            + format.extension;

            Path destination =
                    realDirectory.resolve(storedFilename);

            StoredDocument storedDocument =
                    new StoredDocument(
                            originalFilename,
                            groomingDirectory
                                    .resolve(storedFilename)
                                    .toString(),
                            format.contentType,
                            actualSize
                    );

            // Move only after successful validation.
            // Do not overwrite an existing file.

            Files.move(
                    temporaryFile,
                    destination
            );

            return storedDocument;

        } catch (IOException | RuntimeException exception) {

            try {
                Files.deleteIfExists(temporaryFile);
            } catch (IOException cleanupException) {
                exception.addSuppressed(cleanupException);
            }

            throw exception;
        }
    }

    // --------------------------------------------------
    // Check reported upload size.
    // --------------------------------------------------

    private void validateFileSize(
            MultipartFile file
    ) {

        if (file == null || file.isEmpty()) {

            throw new InvalidDocumentException(
                    "Please select a vaccine record."
            );
        }

        if (file.getSize() <= 0
                || file.getSize() > MAX_UPLOAD_SIZE_BYTES) {

            throw new InvalidDocumentException(
                    "Vaccine records cannot exceed 20 MB."
            );
        }
    }

    // --------------------------------------------------
    // Validate original filename.
    // --------------------------------------------------

    private String validateOriginalFilename(
            String filename
    ) {

        if (filename == null || filename.isBlank()) {

            throw new InvalidDocumentException(
                    "Invalid vaccine document filename."
            );
        }

        String cleanedFilename = filename.trim();

        if (cleanedFilename.length() > 255
                || cleanedFilename.contains("/")
                || cleanedFilename.contains("\\")
                || cleanedFilename.chars()
                .anyMatch(Character::isISOControl)) {

            throw new InvalidDocumentException(
                    "Invalid vaccine document filename."
            );
        }

        return cleanedFilename;
    }

    // --------------------------------------------------
    // Determine supported format using the extension.
    // --------------------------------------------------

    private FileFormat determineFileFormat(
            String filename
    ) {

        int extensionIndex = filename.lastIndexOf('.');

        if (extensionIndex <= 0
                || extensionIndex == filename.length() - 1) {

            throw unsupportedFileFormat();
        }

        String extension = filename
                .substring(extensionIndex + 1)
                .toLowerCase(Locale.ROOT);

        return switch (extension) {

            case "pdf" -> FileFormat.PDF;

            case "jpg", "jpeg" -> FileFormat.JPEG;

            case "png" -> FileFormat.PNG;

            case "heic" -> FileFormat.HEIC;

            case "heif" -> FileFormat.HEIF;

            default -> throw unsupportedFileFormat();
        };
    }

    private InvalidDocumentException unsupportedFileFormat() {

        return new InvalidDocumentException(
                "Please upload a PDF, JPG, JPEG, PNG, HEIC or HEIF file."
        );
    }

    // --------------------------------------------------
    // Check the browser-reported content type.
    //
    // Generic binary content types are permitted because
    // some browsers may not identify the type correctly.
    // File signatures are checked separately.
    // --------------------------------------------------

    private void validateDeclaredContentType(
            String contentType,
            FileFormat format
    ) {

        if (contentType == null
                || contentType.isBlank()) {

            return;
        }

        String normalizedContentType = contentType
                .trim()
                .toLowerCase(Locale.ROOT);

        if ("application/octet-stream"
                .equals(normalizedContentType)) {

            return;
        }

        if (format == FileFormat.JPEG
                && "image/jpg".equals(normalizedContentType)) {

            return;
        }

        // Some devices or browsers may identify HEIC
        // documents as HEIF, or vice versa.

        if (format == FileFormat.HEIC
                || format == FileFormat.HEIF) {

            if ("image/heic".equals(normalizedContentType)
                    || "image/heif".equals(normalizedContentType)) {

                return;
            }
        }

        if (!format.contentType.equals(normalizedContentType)) {

            throw new InvalidDocumentException(
                    "The document type does not match "
                            + "the selected filename."
            );
        }
    }

    // --------------------------------------------------
    // Create grooming storage directory when needed.
    // --------------------------------------------------

    private Path createAndResolveGroomingDirectory()
            throws IOException {

        Files.createDirectories(groomingDirectory);

        return resolveRealGroomingDirectory();
    }

    private Path resolveRealGroomingDirectory()
            throws IOException {

        Path realUploadRoot =
                uploadRoot.toRealPath();

        Path realGroomingDirectory =
                groomingDirectory.toRealPath();

        if (!realGroomingDirectory.equals(
                realUploadRoot.resolve("grooming")
        ) || !Files.isDirectory(realGroomingDirectory)) {

            throw new IOException(
                    "Invalid grooming storage directory."
            );
        }

        return realGroomingDirectory;
    }

    // --------------------------------------------------
    // Copy uploaded content while enforcing actual size.
    //
    // Do not rely exclusively on getSize().
    // --------------------------------------------------

    private long copyWithSizeLimit(
            MultipartFile file,
            Path destination
    ) throws IOException {

        long totalBytes = 0;

        byte[] buffer = new byte[8192];

        try (
                InputStream input = file.getInputStream();
                OutputStream output =
                        Files.newOutputStream(destination)
        ) {

            int bytesRead;

            while ((bytesRead = input.read(buffer)) != -1) {

                totalBytes += bytesRead;

                if (totalBytes > MAX_UPLOAD_SIZE_BYTES) {

                    throw new InvalidDocumentException(
                            "Vaccine records cannot exceed 20 MB."
                    );
                }

                output.write(
                        buffer,
                        0,
                        bytesRead
                );
            }
        }

        if (totalBytes == 0) {

            throw new InvalidDocumentException(
                    "The vaccine document is empty."
            );
        }

        return totalBytes;
    }

    // --------------------------------------------------
    // Validate basic file signatures.
    //
    // This is format validation, not a complete document
    // integrity or malware scan.
    // --------------------------------------------------

    private void validateFileSignature(
            Path file,
            FileFormat format
    ) throws IOException {

        byte[] header;

        try (InputStream input = Files.newInputStream(file)) {

            header = input.readNBytes(8);
        }

        boolean validSignature = switch (format) {

            case PDF -> startsWith(
                    header,
                    "%PDF-".getBytes(
                            StandardCharsets.US_ASCII
                    )
            );

            case JPEG -> startsWith(
                    header,
                    new byte[]{
                            (byte) 0xFF,
                            (byte) 0xD8,
                            (byte) 0xFF
                    }
            );

            case PNG -> startsWith(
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
            );

            case HEIC, HEIF ->
                    hasHeifSignature(file, format);
        };

        if (!validSignature) {

            throw new InvalidDocumentException(
                    "The uploaded document does not match "
                            + "its expected file format."
            );
        }
    }

    private boolean hasHeifSignature(
            Path file,
            FileFormat format
    ) throws IOException {

        byte[] header;

        // Read only a bounded portion of the document.
        // We do not need to decode the complete image.

        try (InputStream input = Files.newInputStream(file)) {

            header = input.readNBytes(4096);
        }

        if (header.length < 16) {
            return false;
        }

        // ISO Base Media File Format files commonly begin
        // with a file type box, identified by "ftyp".

        if (!"ftyp".equals(readBrand(header, 4))) {
            return false;
        }

        long boxSize = Integer.toUnsignedLong(
                ByteBuffer.wrap(header).getInt()
        );

        // Validate the declared box length before reading
        // any major or compatible brands.

        if (boxSize < 16
                || boxSize > header.length
                || (boxSize - 16) % 4 != 0
                || boxSize >= Files.size(file)) {

            return false;
        }

        String majorBrand = readBrand(header, 8);

        Set<String> brands = new HashSet<>();

        brands.add(majorBrand);

        // Byte positions 12-15 contain the minor version.
        // Compatible brands begin at byte 16.

        for (int offset = 16;
             offset + 4 <= boxSize;
             offset += 4) {

            brands.add(readBrand(header, offset));
        }

        Set<String> heicBrands = Set.of(
                "heic",
                "heix",
                "heim",
                "heis"
        );

        Set<String> heifBrands = Set.of(
                "mif1",
                "mif2"
        );

        // Require a recognized still-image major brand.

        boolean recognizedMajorBrand =
                heicBrands.contains(majorBrand)
                        || heifBrands.contains(majorBrand);

        if (!recognizedMajorBrand) {
            return false;
        }

        // AVIF uses a related container format but is not
        // one of our supported vaccine document formats.

        if (brands.contains("avif")
                || brands.contains("avis")) {

            return false;
        }

        boolean containsHeicBrand = brands.stream()
                .anyMatch(heicBrands::contains);

        boolean containsHeifBrand = brands.stream()
                .anyMatch(heifBrands::contains);

        if (format == FileFormat.HEIC) {

            return containsHeicBrand;
        }

        return containsHeicBrand || containsHeifBrand;
    }

    private String readBrand(
            byte[] data,
            int offset
    ) {

        return new String(
                data,
                offset,
                4,
                StandardCharsets.US_ASCII
        );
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

    // --------------------------------------------------
    // Existing document availability check.
    // --------------------------------------------------

    public boolean isDocumentAvailable(
            GroomingDocument document
    ) {

        return resolveAvailablePath(document).isPresent();
    }

    // --------------------------------------------------
    // Resolve an existing grooming document safely.
    // This method does not authorize customer access.
    // --------------------------------------------------

    public Optional<Path> resolveAvailablePath(
            GroomingDocument document
    ) {

        if (document == null) {
            return Optional.empty();
        }

        return resolveAvailablePath(
                document.getFilePath()
        );
    }

    private Optional<Path> resolveAvailablePath(
            String filePath
    ) {

        if (filePath == null || filePath.isBlank()) {
            return Optional.empty();
        }

        try {

            Path storedPath = Path.of(filePath);

            if (!storedPath.isAbsolute()) {
                return Optional.empty();
            }

            storedPath = storedPath.normalize();

            if (!storedPath.startsWith(groomingDirectory)) {
                return Optional.empty();
            }

            Path realGroomingDirectory =
                    resolveRealGroomingDirectory();

            Path realStoredPath =
                    storedPath.toRealPath();

            if (!realStoredPath.startsWith(realGroomingDirectory)) {
                return Optional.empty();
            }

            if (!Files.isRegularFile(realStoredPath)
                    || !Files.isReadable(realStoredPath)
                    || Files.size(realStoredPath) == 0) {

                return Optional.empty();
            }

            return Optional.of(realStoredPath);

        } catch (
                IOException
                | IllegalArgumentException
                | SecurityException exception
        ) {

            return Optional.empty();
        }
    }

    // --------------------------------------------------
    // Delete a newly stored document if request
    // persistence fails.
    //
    // This is for internal use only, not a public endpoint.
    // --------------------------------------------------

    public void deleteStoredDocument(
            StoredDocument storedDocument
    ) throws IOException {

        if (storedDocument == null) {
            return;
        }

        Path storedPath = Path.of(
                storedDocument.filePath()
        );

        if (!storedPath.isAbsolute()) {

            throw new IOException(
                    "Invalid grooming document path."
            );
        }

        storedPath = storedPath.normalize();

        // Only allow deletion of files directly inside
        // the grooming directory.

        if (!groomingDirectory.equals(storedPath.getParent())) {

            throw new IOException(
                    "Invalid grooming document path."
            );
        }

        String storedFilename =
                storedPath.getFileName().toString();

        // Only allow server-generated document filenames.

        if (!storedFilename.matches(
                "[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-"
                        + "[0-9a-f]{4}-[0-9a-f]{12}"
                        + "\\.(pdf|jpg|png|heic|heif)"
        )) {

            throw new IOException(
                    "Invalid stored grooming filename."
            );
        }

        // Directory must still resolve to the intended location.

        resolveRealGroomingDirectory();

        Files.deleteIfExists(storedPath);
    }
}