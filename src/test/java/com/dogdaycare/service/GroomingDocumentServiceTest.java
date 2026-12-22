package com.dogdaycare.service;

import com.dogdaycare.model.GroomingDocument;
import com.dogdaycare.service
        .GroomingDocumentService.StoredDocument;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.multipart.MultipartFile;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.ByteBuffer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class GroomingDocumentServiceTest {

    @TempDir
    Path uploadDirectory;

    private GroomingDocumentService service;

    @BeforeEach
    void setup() {

        service = new GroomingDocumentService(
                uploadDirectory.toString()
        );
    }

    // --------------------------------------------------
    // TEST 1: Store a PDF and preserve metadata.
    // --------------------------------------------------

    @Test
    void storesPdfWithGeneratedFilename()
            throws IOException {

        byte[] content = pdfTestContent();

        MockMultipartFile upload = new MockMultipartFile(
                "vaccineRecord",
                "Buddy Vaccine Record.pdf",
                "application/pdf",
                content
        );

        StoredDocument stored =
                service.storeDocument(upload);

        Path path = Path.of(stored.filePath());

        assertThat(path).exists();

        assertThat(path.getParent())
                .isEqualTo(
                        uploadDirectory.resolve("grooming")
                );

        assertThat(path.getFileName().toString())
                .matches("[0-9a-f-]{36}\\.pdf");

        assertThat(stored.fileName())
                .isEqualTo("Buddy Vaccine Record.pdf");

        assertThat(stored.fileType())
                .isEqualTo("application/pdf");

        assertThat(stored.sizeBytes())
                .isEqualTo(content.length);

        assertThat(Files.readAllBytes(path))
                .containsExactly(content);

        GroomingDocument document =
                new GroomingDocument();

        document.setFilePath(stored.filePath());

        assertThat(service.isDocumentAvailable(document))
                .isTrue();
    }

    // --------------------------------------------------
    // TEST 2: JPEG and PNG uploads.
    // --------------------------------------------------

    @Test
    void acceptsSupportedImageFormats()
            throws IOException {

        byte[] jpegContent =
                generateImage("jpg");

        MockMultipartFile jpegUpload =
                new MockMultipartFile(
                        "vaccineRecord",
                        "vaccine.JPEG",
                        "image/jpeg",
                        jpegContent
                );

        StoredDocument jpeg =
                service.storeDocument(jpegUpload);

        assertThat(jpeg.fileType())
                .isEqualTo("image/jpeg");

        assertThat(jpeg.filePath())
                .endsWith(".jpg");

        assertThat(Path.of(jpeg.filePath()))
                .exists();

        byte[] pngContent =
                generateImage("png");

        MockMultipartFile pngUpload =
                new MockMultipartFile(
                        "vaccineRecord",
                        "vaccine.png",
                        "image/png",
                        pngContent
                );

        StoredDocument png =
                service.storeDocument(pngUpload);

        assertThat(png.fileType())
                .isEqualTo("image/png");

        assertThat(png.filePath())
                .endsWith(".png");

        assertThat(Path.of(png.filePath()))
                .exists();
    }

    // --------------------------------------------------
    // TEST 3: Unsupported extensions.
    // --------------------------------------------------

    @Test
    void rejectsUnsupportedFileExtension() {

        MockMultipartFile upload =
                new MockMultipartFile(
                        "vaccineRecord",
                        "vaccine.exe",
                        "application/octet-stream",
                        pdfTestContent()
                );

        assertThatThrownBy(() ->
                service.storeDocument(upload)
        )
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining(
                        "PDF, JPG, JPEG, PNG, HEIC or HEIF"
                );
    }

    // --------------------------------------------------
    // TEST 4: Mismatched declared content type.
    // --------------------------------------------------

    @Test
    void rejectsMismatchedContentType() {

        MockMultipartFile upload =
                new MockMultipartFile(
                        "vaccineRecord",
                        "vaccine.pdf",
                        "image/png",
                        pdfTestContent()
                );

        assertThatThrownBy(() ->
                service.storeDocument(upload)
        )
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining(
                        "does not match the selected filename"
                );
    }

    // --------------------------------------------------
    // TEST 5: Reject invalid signatures and clean up.
    // --------------------------------------------------

    @Test
    void rejectsInvalidFileSignatureAndRemovesTemporaryFile()
            throws IOException {

        MockMultipartFile upload =
                new MockMultipartFile(
                        "vaccineRecord",
                        "vaccine.pdf",
                        "application/pdf",
                        "Not a PDF".getBytes(
                                StandardCharsets.UTF_8
                        )
                );

        assertThatThrownBy(() ->
                service.storeDocument(upload)
        )
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining(
                        "expected file format"
                );

        assertThatGroomingDirectoryIsEmpty();
    }

    // --------------------------------------------------
    // TEST 6: Empty upload.
    // --------------------------------------------------

    @Test
    void rejectsEmptyUpload() {

        MockMultipartFile upload =
                new MockMultipartFile(
                        "vaccineRecord",
                        "vaccine.pdf",
                        "application/pdf",
                        new byte[0]
                );

        assertThatThrownBy(() ->
                service.storeDocument(upload)
        )
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining(
                        "Please select a vaccine record"
                );
    }

    // --------------------------------------------------
    // TEST 7: Reported file size exceeds the limit.
    // --------------------------------------------------

    @Test
    void rejectsOversizedReportedFile() {

        MultipartFile upload =
                mock(MultipartFile.class);

        when(upload.isEmpty())
                .thenReturn(false);

        when(upload.getSize())
                .thenReturn(
                        GroomingDocumentService
                                .MAX_UPLOAD_SIZE_BYTES + 1
                );

        assertThatThrownBy(() ->
                service.storeDocument(upload)
        )
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("20 MB");
    }

    // --------------------------------------------------
    // TEST 8: Actual file size exceeds the reported size.
    // --------------------------------------------------

    @Test
    void enforcesActualFileSizeAndRemovesTemporaryFile()
            throws IOException {

        MultipartFile upload =
                mock(MultipartFile.class);

        byte[] oversizedContent = new byte[
                (int) GroomingDocumentService
                        .MAX_UPLOAD_SIZE_BYTES + 1
                ];

        when(upload.isEmpty())
                .thenReturn(false);

        when(upload.getSize())
                .thenReturn(1024L);

        when(upload.getOriginalFilename())
                .thenReturn("vaccine.pdf");

        when(upload.getContentType())
                .thenReturn("application/pdf");

        when(upload.getInputStream())
                .thenReturn(
                        new ByteArrayInputStream(
                                oversizedContent
                        )
                );

        assertThatThrownBy(() ->
                service.storeDocument(upload)
        )
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("20 MB");

        assertThatGroomingDirectoryIsEmpty();
    }

    // --------------------------------------------------
    // TEST 9: Reject filenames containing path separators.
    // --------------------------------------------------

    @Test
    void rejectsFilenameContainingPathTraversal() {

        MockMultipartFile upload =
                new MockMultipartFile(
                        "vaccineRecord",
                        "../vaccine.pdf",
                        "application/pdf",
                        pdfTestContent()
                );

        assertThatThrownBy(() ->
                service.storeDocument(upload)
        )
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining(
                        "Invalid vaccine document filename"
                );
    }

    // --------------------------------------------------
    // TEST 10: Cleanup stored document after failure.
    // --------------------------------------------------

    @Test
    void removesStoredDocumentWithoutAffectingOtherFiles()
            throws IOException {

        MockMultipartFile upload =
                new MockMultipartFile(
                        "vaccineRecord",
                        "vaccine.pdf",
                        "application/pdf",
                        pdfTestContent()
                );

        StoredDocument first =
                service.storeDocument(upload);

        StoredDocument second =
                service.storeDocument(upload);

        assertThat(first.filePath())
                .isNotEqualTo(second.filePath());

        service.deleteStoredDocument(first);

        assertThat(Path.of(first.filePath()))
                .doesNotExist();

        assertThat(Path.of(second.filePath()))
                .exists();

        // Cleanup can safely be repeated.

        service.deleteStoredDocument(first);

        assertThat(Path.of(second.filePath()))
                .exists();

        GroomingDocument removedDocument =
                new GroomingDocument();

        removedDocument.setFilePath(first.filePath());

        assertThat(
                service.isDocumentAvailable(removedDocument)
        ).isFalse();
    }

    // --------------------------------------------------
// TEST 11: Store and clean up a HEIC document.
// --------------------------------------------------

    @Test
    void acceptsAndRemovesHeicDocument()
            throws IOException {

        byte[] content = heifTestContent(
                "heic",
                "mif1",
                "heic"
        );

        MockMultipartFile upload =
                new MockMultipartFile(
                        "vaccineRecord",
                        "IMG_1234.HEIC",
                        "image/heic",
                        content
                );

        StoredDocument stored =
                service.storeDocument(upload);

        assertThat(stored.fileName())
                .isEqualTo("IMG_1234.HEIC");

        assertThat(stored.fileType())
                .isEqualTo("image/heic");

        assertThat(stored.filePath())
                .endsWith(".heic");

        Path path = Path.of(stored.filePath());

        assertThat(path).exists();

        assertThat(Files.readAllBytes(path))
                .containsExactly(content);

        service.deleteStoredDocument(stored);

        assertThat(path).doesNotExist();
    }

// --------------------------------------------------
// TEST 12: Store and clean up a HEIF document.
// --------------------------------------------------

    @Test
    void acceptsAndRemovesHeifDocument()
            throws IOException {

        byte[] content = heifTestContent(
                "mif1",
                "mif1"
        );

        MockMultipartFile upload =
                new MockMultipartFile(
                        "vaccineRecord",
                        "vaccine.heif",
                        "image/heif",
                        content
                );

        StoredDocument stored =
                service.storeDocument(upload);

        assertThat(stored.fileType())
                .isEqualTo("image/heif");

        assertThat(stored.filePath())
                .endsWith(".heif");

        Path path = Path.of(stored.filePath());

        assertThat(path).exists();

        service.deleteStoredDocument(stored);

        assertThat(path).doesNotExist();
    }

// --------------------------------------------------
// TEST 13: HEIC identified through compatible brands
// and an alternate declared content type.
// --------------------------------------------------

    @Test
    void acceptsHeicCompatibleBrandAndAlternateContentType()
            throws IOException {

        byte[] content = heifTestContent(
                "mif1",
                "mif1",
                "heic"
        );

        MockMultipartFile upload =
                new MockMultipartFile(
                        "vaccineRecord",
                        "IMG_5678.heic",
                        "image/heif",
                        content
                );

        StoredDocument stored =
                service.storeDocument(upload);

        assertThat(stored.fileType())
                .isEqualTo("image/heic");

        assertThat(Path.of(stored.filePath()))
                .exists();
    }

// --------------------------------------------------
// TEST 14: Reject an MP4 container renamed as HEIC.
// --------------------------------------------------

    @Test
    void rejectsVideoRenamedAsHeic()
            throws IOException {

        byte[] content = heifTestContent(
                "mp42",
                "isom",
                "mp42"
        );

        MockMultipartFile upload =
                new MockMultipartFile(
                        "vaccineRecord",
                        "video.heic",
                        "image/heic",
                        content
                );

        assertThatThrownBy(() ->
                service.storeDocument(upload)
        )
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("expected file format");

        assertThatGroomingDirectoryIsEmpty();
    }

// --------------------------------------------------
// TEST 15: Reject AVIF renamed as HEIF.
// --------------------------------------------------

    @Test
    void rejectsAvifRenamedAsHeif()
            throws IOException {

        byte[] content = heifTestContent(
                "mif1",
                "mif1",
                "avif"
        );

        MockMultipartFile upload =
                new MockMultipartFile(
                        "vaccineRecord",
                        "image.heif",
                        "image/heif",
                        content
                );

        assertThatThrownBy(() ->
                service.storeDocument(upload)
        )
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("expected file format");

        assertThatGroomingDirectoryIsEmpty();
    }

// --------------------------------------------------
// TEST 16: Reject a truncated HEIC file type box.
// --------------------------------------------------

    @Test
    void rejectsTruncatedHeicHeader()
            throws IOException {

        byte[] content = ByteBuffer.allocate(16)

                // Claims that the box has 128 bytes,
                // although only 16 are available.

                .putInt(128)
                .put("ftyp".getBytes(
                        StandardCharsets.US_ASCII
                ))
                .put("heic".getBytes(
                        StandardCharsets.US_ASCII
                ))
                .putInt(0)
                .array();

        MockMultipartFile upload =
                new MockMultipartFile(
                        "vaccineRecord",
                        "truncated.heic",
                        "image/heic",
                        content
                );

        assertThatThrownBy(() ->
                service.storeDocument(upload)
        )
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("expected file format");

        assertThatGroomingDirectoryIsEmpty();
    }

    // --------------------------------------------------
    // Helpers
    // --------------------------------------------------

    private byte[] pdfTestContent() {

        return """
                %PDF-1.4
                Test document content
                %%EOF
                """.getBytes(
                StandardCharsets.US_ASCII
        );
    }

    private byte[] generateImage(
            String format
    ) throws IOException {

        BufferedImage image = new BufferedImage(
                10,
                10,
                BufferedImage.TYPE_INT_RGB
        );

        try (
                ByteArrayOutputStream output =
                        new ByteArrayOutputStream()
        ) {

            boolean written =
                    ImageIO.write(
                            image,
                            format,
                            output
                    );

            assertThat(written).isTrue();

            return output.toByteArray();
        }
    }

    private void assertThatGroomingDirectoryIsEmpty()
            throws IOException {

        Path directory =
                uploadDirectory.resolve("grooming");

        try (var files = Files.list(directory)) {

            assertThat(files.toList())
                    .isEmpty();
        }
    }

    private byte[] heifTestContent(
            String majorBrand,
            String... compatibleBrands
    ) {

        int boxSize =
                16 + compatibleBrands.length * 4;

        ByteBuffer buffer =
                ByteBuffer.allocate(boxSize + 8);

        // File type box.

        buffer.putInt(boxSize);

        buffer.put(
                "ftyp".getBytes(
                        StandardCharsets.US_ASCII
                )
        );

        buffer.put(
                majorBrand.getBytes(
                        StandardCharsets.US_ASCII
                )
        );

        // Minor version.

        buffer.putInt(0);

        for (String brand : compatibleBrands) {

            buffer.put(
                    brand.getBytes(
                            StandardCharsets.US_ASCII
                    )
            );
        }

        // Additional box to simulate a document
        // containing more than just the file type box.

        buffer.putInt(8);

        buffer.put(
                "mdat".getBytes(
                        StandardCharsets.US_ASCII
                )
        );

        return buffer.array();
    }
}