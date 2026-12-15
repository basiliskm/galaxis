package gr.aueb.cf.galaxis.service;

import gr.aueb.cf.galaxis.core.exceptions.EntityInvalidArgumentException;
import gr.aueb.cf.galaxis.core.exceptions.EntityNotFoundException;
import gr.aueb.cf.galaxis.model.StoredFile;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockMultipartFile;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FileStorageServiceTest {
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-08T10:00:00Z"), ZoneId.of("Europe/Athens"));
    private static final byte[] PDF = "%PDF-1.7\n1 0 obj\n<<>>\nendobj\n%%EOF".getBytes(StandardCharsets.US_ASCII);

    @TempDir
    private Path tmp;

    private Path uploads;
    private FileStorageService storage;

    @BeforeEach
    void setUp() {
        uploads = tmp.resolve("uploads");
        storage = new FileStorageService(uploads.toString(), CLOCK);
    }

    private static MockMultipartFile file(String name, String contentType, byte[] content) {
        return new MockMultipartFile("cv", name, contentType, content);
    }

    @Test
    void aPdfIsStoredUnderTheMonthWithARandomName() throws Exception {
        StoredFile stored = storage.storeCv(file("Maria CV.pdf", "application/pdf", PDF));

        assertThat(stored.fileName()).isEqualTo("Maria CV.pdf");
        assertThat(stored.contentType()).isEqualTo("application/pdf");
        assertThat(stored.sizeBytes()).isEqualTo(PDF.length);
        assertThat(stored.storagePath()).matches("2026/12/[0-9a-f-]{36}\\.pdf");
        assertThat(Files.readAllBytes(uploads.resolve(stored.storagePath()))).isEqualTo(PDF);
    }

    @Test
    void whatTheBrowserClaimsDoesNotMatterOnlyTheBytes() throws Exception {
        // Δηλώνεται PDF αλλά είναι εκτελέσιμο: απορρίπτεται.
        assertThatThrownBy(() -> storage.storeCv(file("cv.pdf", "application/pdf", "MZ\u0090\u0000".getBytes(StandardCharsets.ISO_8859_1))))
                .isInstanceOf(EntityInvalidArgumentException.class)
                .hasMessageContaining("PDF");
        // Πραγματικό PDF με «λάθος» Content-Type: γίνεται δεκτό ως PDF.
        StoredFile stored = storage.storeCv(file("cv", "application/octet-stream", PDF));
        assertThat(stored.contentType()).isEqualTo("application/pdf");
    }

    @Test
    void aCopyOfTheAccountCvIsANewFileThatOutlivesTheOriginal() throws Exception {
        StoredFile account = storage.storeCv(file("Maria CV.pdf", "application/pdf", PDF));

        StoredFile copy = storage.copyCv(account);
        storage.delete(account.storagePath());

        assertThat(copy.storagePath()).isNotEqualTo(account.storagePath()).matches("2026/12/[0-9a-f-]{36}\\.pdf");
        assertThat(copy.fileName()).isEqualTo("Maria CV.pdf");
        assertThat(Files.readAllBytes(uploads.resolve(copy.storagePath()))).isEqualTo(PDF);
        assertThatThrownBy(() -> storage.copyCv(account)).isInstanceOf(EntityNotFoundException.class);
    }

    @Test
    void aMissingOrEmptyFileIsRejected() {
        assertThatThrownBy(() -> storage.storeCv(null)).isInstanceOf(EntityInvalidArgumentException.class);
        assertThatThrownBy(() -> storage.storeCv(file("cv.pdf", "application/pdf", new byte[0])))
                .isInstanceOf(EntityInvalidArgumentException.class)
                .hasMessageContaining("required");
    }

    @Test
    void aFileOverFiveMegabytesIsRejected() {
        byte[] big = Arrays.copyOf(PDF, 5 * 1024 * 1024 + 1);

        assertThatThrownBy(() -> storage.storeCv(file("cv.pdf", "application/pdf", big)))
                .isInstanceOf(EntityInvalidArgumentException.class)
                .hasMessageContaining("5 MB");
    }

    @Test
    void folderTricksInTheNameNeverBecomeAPath() throws Exception {
        StoredFile stored = storage.storeCv(file("..\\..\\windows\\evil.pdf", "application/pdf", PDF));

        assertThat(stored.fileName()).isEqualTo("evil.pdf");
        assertThat(uploads.resolve(stored.storagePath()).normalize()).startsWith(uploads);
    }

    @Test
    void loadingRefusesPathsOutsideTheUploadFolder() throws Exception {
        Files.writeString(tmp.resolve("secret.txt"), "x");   // δίπλα στον φάκελο, όχι μέσα

        assertThatThrownBy(() -> storage.load("../secret.txt")).isInstanceOf(EntityNotFoundException.class);
        assertThatThrownBy(() -> storage.load("2026/12/missing.pdf")).isInstanceOf(EntityNotFoundException.class);
    }

    @Test
    void aStoredFileCanBeLoadedAndDeleted() throws Exception {
        StoredFile stored = storage.storeCv(file("cv.pdf", "application/pdf", PDF));

        assertThat(storage.load(stored.storagePath()).getContentAsByteArray()).isEqualTo(PDF);

        storage.delete(stored.storagePath());
        assertThat(uploads.resolve(stored.storagePath())).doesNotExist();
        storage.delete(stored.storagePath());   // δεύτερη φορά: δεν πετά τίποτα
    }

    @Test
    void anAttachmentIsJudgedByItsContentAndOnlyItsOwnFolderIsServed() throws Exception {
        StoredFile pdf = storage.storeAttachment(new MockMultipartFile("file", "offer.png", "image/png", PDF));
        assertThat(pdf.contentType()).isEqualTo("application/pdf");
        assertThat(pdf.fileName()).isEqualTo("offer.png");
        assertThat(pdf.storagePath()).startsWith("messages/2026/12/").endsWith(".pdf");
        assertThat(storage.loadAttachment(pdf.storagePath()).exists()).isTrue();

        assertThat(FileStorageService.attachmentType(zip("xl/workbook.xml"))).isEqualTo(FileStorageService.XLSX);
        assertThat(FileStorageService.attachmentType(zip("word/document.xml"))).isEqualTo(FileStorageService.DOCX);
        assertThat(FileStorageService.attachmentType(zip("ppt/slide1.xml"))).isNull();
        assertThat(FileStorageService.attachmentType("MZ".getBytes(StandardCharsets.US_ASCII))).isNull();
        assertThat(FileStorageService.attachmentType(new byte[] { 'P', 'K', 3, 4, 0 })).isNull();

        assertThatThrownBy(() -> storage.storeAttachment(new MockMultipartFile("file", "a.exe", null, "MZ".getBytes())))
                .isInstanceOf(EntityInvalidArgumentException.class);
        assertThatThrownBy(() -> storage.storeAttachment(new MockMultipartFile("file", "big.pdf", null,
                new byte[(int) gr.aueb.cf.galaxis.model.Message.MAX_FILE_BYTES + 1])))
                .isInstanceOf(EntityInvalidArgumentException.class)
                .hasMessageContaining("5 MB");
        // Ένα βιογραφικό δεν σερβίρεται από εδώ.
        StoredFile cv = storage.storeCv(file("cv.pdf", "application/pdf", PDF));
        assertThatThrownBy(() -> storage.loadAttachment(cv.storagePath())).isInstanceOf(EntityNotFoundException.class);
        assertThatThrownBy(() -> storage.loadAttachment("messages/../../secret.txt"))
                .isInstanceOf(EntityNotFoundException.class);
    }

    private static byte[] zip(String entry) throws Exception {
        java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
        try (java.util.zip.ZipOutputStream zip = new java.util.zip.ZipOutputStream(bytes)) {
            zip.putNextEntry(new java.util.zip.ZipEntry(entry));
            zip.write(1);
        }
        return bytes.toByteArray();
    }
}
