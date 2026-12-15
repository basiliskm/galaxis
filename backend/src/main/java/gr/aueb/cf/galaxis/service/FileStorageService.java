package gr.aueb.cf.galaxis.service;

import gr.aueb.cf.galaxis.core.exceptions.EntityInvalidArgumentException;
import gr.aueb.cf.galaxis.core.exceptions.EntityNotFoundException;
import gr.aueb.cf.galaxis.model.Application;
import gr.aueb.cf.galaxis.model.Message;
import gr.aueb.cf.galaxis.model.StoredFile;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Clock;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

@Service
@Slf4j
public class FileStorageService implements IFileStorageService {
    private static final byte[] PDF_SIGNATURE = "%PDF-".getBytes(StandardCharsets.US_ASCII);
    private static final int MAX_NAME_LENGTH = 255;
    public static final long MAX_IMAGE_BYTES = 2L * 1024 * 1024;
    private static final String IMAGES = "images";
    private static final String ATTACHMENTS = "messages";
    public static final String DOCX = "application/vnd.openxmlformats-officedocument.wordprocessingml.document";
    public static final String XLSX = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
    private static final Map<String, String> ATTACHMENT_EXTENSIONS = Map.of(
            "application/pdf", "pdf", "image/png", "png", "image/jpeg", "jpg", "image/webp", "webp", DOCX, "docx", XLSX, "xlsx");
    private static final Pattern IMAGE_NAME =
            Pattern.compile("^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\\.(png|jpg|webp)$");
    private static final Map<String, String> IMAGE_TYPES =
            Map.of("png", "image/png", "jpg", "image/jpeg", "webp", "image/webp");

    private final Path root;
    private final Clock clock;

    public FileStorageService(@Value("${app.storage.upload-dir}") String uploadDir, Clock clock) {
        this.root = Path.of(uploadDir).toAbsolutePath().normalize();
        this.clock = clock;
    }

    @Override
    public StoredFile storeCv(MultipartFile file) throws EntityInvalidArgumentException {
        if (file == null || file.isEmpty()) {
            throw new EntityInvalidArgumentException("Cv", "A CV is required");
        }
        if (file.getSize() > Application.MAX_CV_BYTES) {
            throw new EntityInvalidArgumentException("Cv", "The CV must be at most 5 MB");
        }
        if (!startsWithPdfSignature(file)) {
            throw new EntityInvalidArgumentException("Cv", "The CV must be a PDF file");
        }

        String relative = newCvPath();
        Path target = root.resolve(relative);
        try (InputStream in = file.getInputStream()) {
            Files.createDirectories(target.getParent());
            Files.copy(in, target, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            throw new UncheckedIOException("Could not store the CV", e);
        }
        log.info("CV stored path={} bytes={}", relative, file.getSize());
        return new StoredFile(cleanName(file.getOriginalFilename(), "cv.pdf"), Application.CV_CONTENT_TYPE, file.getSize(), relative);
    }

    // Η αίτηση παίρνει δικό της αντίγραφο του βιογραφικού του λογαριασμού: αν ο υποψήφιος το αλλάξει
    // ή το σβήσει αργότερα, η εταιρεία βλέπει ακόμη αυτό που της στάλθηκε.
    @Override
    public StoredFile copyCv(StoredFile cv) throws EntityNotFoundException {
        Path source = root.resolve(cv.storagePath()).normalize();
        if (!source.startsWith(root) || !Files.isRegularFile(source)) {
            throw new EntityNotFoundException("Cv", "The CV file is missing");
        }
        String relative = newCvPath();
        Path target = root.resolve(relative);
        try {
            Files.createDirectories(target.getParent());
            Files.copy(source, target, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            throw new UncheckedIOException("Could not copy the CV", e);
        }
        log.info("CV copied from={} to={}", cv.storagePath(), relative);
        return new StoredFile(cv.fileName(), Application.CV_CONTENT_TYPE, cv.sizeBytes(), relative);
    }

    @Override
    public Resource load(String storagePath) throws EntityNotFoundException {
        Path file = root.resolve(storagePath).normalize();
        if (!file.startsWith(root) || !Files.isRegularFile(file)) {
            throw new EntityNotFoundException("Cv", "The CV file is missing");
        }
        return new FileSystemResource(file);
    }

    @Override
    public void delete(String storagePath) {
        try {
            Path file = root.resolve(storagePath).normalize();
            if (file.startsWith(root)) {
                Files.deleteIfExists(file);
            }
        } catch (IOException | RuntimeException e) {
            log.warn("Could not delete CV path={}: {}", storagePath, e.getMessage());
        }
    }

    // Ο τύπος κρίνεται από τα πρώτα bytes, όχι από το όνομα ή το Content-Type του browser.
    @Override
    public String storeImage(MultipartFile file, String field) throws EntityInvalidArgumentException {
        if (file == null || file.isEmpty()) {
            throw new EntityInvalidArgumentException(field, "An image is required");
        }
        if (file.getSize() > MAX_IMAGE_BYTES) {
            throw new EntityInvalidArgumentException(field, "The image must be at most 2 MB");
        }
        try {
            return storeImage(file.getBytes(), field);
        } catch (IOException e) {
            throw new UncheckedIOException("Could not read the image", e);
        }
    }

    @Override
    public String storeImage(byte[] content, String field) throws EntityInvalidArgumentException {
        if (content == null || content.length == 0) {
            throw new EntityInvalidArgumentException(field, "An image is required");
        }
        if (content.length > MAX_IMAGE_BYTES) {
            throw new EntityInvalidArgumentException(field, "The image must be at most 2 MB");
        }
        String extension = imageExtension(content);
        if (extension == null) {
            throw new EntityInvalidArgumentException(field, "The image must be PNG, JPEG or WebP");
        }
        String relative = IMAGES + "/" + UUID.randomUUID() + "." + extension;
        Path target = root.resolve(relative);
        try {
            Files.createDirectories(target.getParent());
            Files.write(target, content);
        } catch (IOException e) {
            throw new UncheckedIOException("Could not store the image", e);
        }
        log.info("Image stored path={} bytes={}", relative, content.length);
        return relative;
    }

    @Override
    public StoredImage loadImage(String name) throws EntityNotFoundException {
        if (name == null || !IMAGE_NAME.matcher(name).matches()) {
            throw new EntityNotFoundException("Image", "No such image");
        }
        Path file = root.resolve(IMAGES).resolve(name).normalize();
        if (!file.startsWith(root) || !Files.isRegularFile(file)) {
            throw new EntityNotFoundException("Image", "No such image");
        }
        return new StoredImage(new FileSystemResource(file), IMAGE_TYPES.get(name.substring(name.lastIndexOf('.') + 1)));
    }

    // Συνημμένο μηνύματος: PDF, εικόνα, Word ή Excel, κρίνεται από τα πρώτα bytes και όχι από το όνομα.
    @Override
    public StoredFile storeAttachment(MultipartFile file) throws EntityInvalidArgumentException {
        if (file == null || file.isEmpty()) {
            throw new EntityInvalidArgumentException("MessageFile", "The file is empty");
        }
        if (file.getSize() > Message.MAX_FILE_BYTES) {
            throw new EntityInvalidArgumentException("MessageFile", "The file must be at most 5 MB");
        }
        byte[] content;
        try {
            content = file.getBytes();
        } catch (IOException e) {
            throw new UncheckedIOException("Could not read the file", e);
        }
        String contentType = attachmentType(content);
        if (contentType == null) {
            throw new EntityInvalidArgumentException("MessageFile", "The file must be PDF, PNG, JPEG, WebP, Word or Excel");
        }
        LocalDate today = LocalDate.now(clock);
        String relative = "%s/%d/%02d/%s.%s".formatted(ATTACHMENTS, today.getYear(), today.getMonthValue(),
                UUID.randomUUID(), ATTACHMENT_EXTENSIONS.get(contentType));
        Path target = root.resolve(relative);
        try {
            Files.createDirectories(target.getParent());
            Files.write(target, content);
        } catch (IOException e) {
            throw new UncheckedIOException("Could not store the file", e);
        }
        log.info("Attachment stored path={} bytes={}", relative, content.length);
        return new StoredFile(cleanName(file.getOriginalFilename(), "file." + ATTACHMENT_EXTENSIONS.get(contentType)),
                contentType, content.length, relative);
    }

    @Override
    public Resource loadAttachment(String storagePath) throws EntityNotFoundException {
        Path file = root.resolve(storagePath).normalize();
        if (!file.startsWith(root.resolve(ATTACHMENTS)) || !Files.isRegularFile(file)) {
            throw new EntityNotFoundException("MessageFile", "The file is missing");
        }
        return new FileSystemResource(file);
    }

    static String attachmentType(byte[] content) {
        if (content.length >= PDF_SIGNATURE.length
                && Arrays.equals(Arrays.copyOf(content, PDF_SIGNATURE.length), PDF_SIGNATURE)) {
            return "application/pdf";
        }
        String image = imageExtension(content);
        if (image != null) {
            return IMAGE_TYPES.get(image);
        }
        if (content.length >= 4 && content[0] == 'P' && content[1] == 'K' && content[2] == 3 && content[3] == 4) {
            return officeType(content);
        }
        return null;
    }

    // Τα docx / xlsx είναι ZIP: ο φάκελος word/ ή xl/ μέσα του λέει ποιο από τα δύο είναι.
    private static String officeType(byte[] content) {
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(content))) {
            ZipEntry entry;
            for (int i = 0; i < 500 && (entry = zip.getNextEntry()) != null; i++) {
                if (entry.getName().startsWith("word/")) {
                    return DOCX;
                }
                if (entry.getName().startsWith("xl/")) {
                    return XLSX;
                }
            }
        } catch (IOException | IllegalArgumentException e) {
            return null;
        }
        return null;
    }

    public static String imageName(String storagePath) {
        return storagePath == null ? null : storagePath.substring(storagePath.lastIndexOf('/') + 1);
    }

    private static String imageExtension(byte[] content) {
        byte[] head = Arrays.copyOf(content, Math.min(content.length, 12));
        if (head.length >= 8 && (head[0] & 0xFF) == 0x89 && head[1] == 'P' && head[2] == 'N' && head[3] == 'G') {
            return "png";
        }
        if (head.length >= 3 && (head[0] & 0xFF) == 0xFF && (head[1] & 0xFF) == 0xD8 && (head[2] & 0xFF) == 0xFF) {
            return "jpg";
        }
        if (head.length >= 12 && new String(head, 0, 4, StandardCharsets.US_ASCII).equals("RIFF")
                && new String(head, 8, 4, StandardCharsets.US_ASCII).equals("WEBP")) {
            return "webp";
        }
        return null;
    }

    private String newCvPath() {
        LocalDate today = LocalDate.now(clock);
        return "%d/%02d/%s.pdf".formatted(today.getYear(), today.getMonthValue(), UUID.randomUUID());
    }

    private static boolean startsWithPdfSignature(MultipartFile file) {
        try (InputStream in = file.getInputStream()) {
            return Arrays.equals(in.readNBytes(PDF_SIGNATURE.length), PDF_SIGNATURE);
        } catch (IOException e) {
            return false;
        }
    }

    private static String cleanName(String original, String fallback) {
        String name = StringUtils.getFilename(StringUtils.cleanPath(original == null ? "" : original.replace('\\', '/')));
        if (name == null || name.isBlank()) {
            return fallback;
        }
        return name.length() > MAX_NAME_LENGTH ? name.substring(name.length() - MAX_NAME_LENGTH) : name;
    }
}
