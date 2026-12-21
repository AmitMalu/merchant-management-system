package com.project2.ism.Service.Chargeback;

import com.project2.ism.Exception.ChargebackApiException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * Keeps proof files for chargeback cases.
 *
 * - Only PDF, JPG and PNG, and the file CONTENT must match its extension (a renamed .exe is refused).
 * - Size and count limits come from application.properties.
 * - The stored name is generated here; the name the client sent is only kept as a label.
 * - Files live outside the general "uploads" folder and are opened only through the case endpoints.
 * - If the database transaction rolls back, the files written in it are removed again.
 */
@Component
public class ChargebackFileService {

    private static final Logger log = LoggerFactory.getLogger(ChargebackFileService.class);

    public record StoredFile(String originalName, String storedPath, String contentType, long sizeBytes) {
    }

    private final Path root;
    private final long maxBytes;
    private final int maxFiles;

    public ChargebackFileService(@Value("${chargeback.storage-dir:chargeback-files}") String storageDir,
                                 @Value("${chargeback.max-file-bytes:5242880}") long maxBytes,
                                 @Value("${chargeback.max-files-per-upload:5}") int maxFiles) {
        this.root = Paths.get(storageDir).toAbsolutePath().normalize();
        this.maxBytes = maxBytes;
        this.maxFiles = maxFiles;
    }

    /** Checks every file first, then stores them all; nothing is stored if one of them is not acceptable. */
    public List<StoredFile> storeAll(Long caseId, List<MultipartFile> files) {
        List<MultipartFile> real = new ArrayList<>();
        if (files != null) {
            for (MultipartFile f : files) {
                if (f != null && !f.isEmpty()) {
                    real.add(f);
                }
            }
        }
        if (real.isEmpty()) {
            return List.of();
        }
        if (real.size() > maxFiles) {
            throw ChargebackApiException.badRequest("You can attach at most " + maxFiles + " files at a time.");
        }
        List<String> kinds = new ArrayList<>();
        for (MultipartFile f : real) {
            kinds.add(check(f));
        }

        List<StoredFile> stored = new ArrayList<>();
        for (int i = 0; i < real.size(); i++) {
            stored.add(write(caseId, real.get(i), kinds.get(i)));
        }
        return stored;
    }

    /** Returns "pdf", "jpg" or "png"; throws when the file is not acceptable. */
    String check(MultipartFile file) {
        String name = cleanName(file.getOriginalFilename());
        if (file.getSize() > maxBytes) {
            throw ChargebackApiException.badRequest("\"" + name + "\" is larger than " + (maxBytes / (1024 * 1024)) + " MB.");
        }
        String ext = extensionOf(name);
        if (!(ext.equals("pdf") || ext.equals("jpg") || ext.equals("jpeg") || ext.equals("png"))) {
            throw ChargebackApiException.badRequest("\"" + name + "\" is not allowed. Only PDF, JPG and PNG files can be attached.");
        }
        String actual;
        try (InputStream in = file.getInputStream()) {
            actual = sniff(in.readNBytes(8));
        } catch (IOException e) {
            throw ChargebackApiException.badRequest("\"" + name + "\" could not be read.");
        }
        String expected = ext.equals("jpeg") ? "jpg" : ext;
        if (actual == null || !actual.equals(expected)) {
            throw ChargebackApiException.badRequest("\"" + name + "\" is not a real " + ext.toUpperCase(Locale.ROOT) + " file.");
        }
        return expected;
    }

    /** The file type from the first bytes, or null. */
    static String sniff(byte[] head) {
        if (head.length >= 4 && head[0] == '%' && head[1] == 'P' && head[2] == 'D' && head[3] == 'F') {
            return "pdf";
        }
        if (head.length >= 8 && (head[0] & 0xFF) == 0x89 && head[1] == 'P' && head[2] == 'N' && head[3] == 'G') {
            return "png";
        }
        if (head.length >= 3 && (head[0] & 0xFF) == 0xFF && (head[1] & 0xFF) == 0xD8 && (head[2] & 0xFF) == 0xFF) {
            return "jpg";
        }
        return null;
    }

    private StoredFile write(Long caseId, MultipartFile file, String kind) {
        String relative = caseId + "/" + UUID.randomUUID() + "." + kind;
        Path target = root.resolve(relative).normalize();
        if (!target.startsWith(root)) {
            throw ChargebackApiException.badRequest("Invalid file name.");
        }
        try {
            Files.createDirectories(target.getParent());
            try (InputStream in = file.getInputStream()) {
                Files.copy(in, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            log.error("Could not store a chargeback file for case {}", caseId, e);
            throw new IllegalStateException("The file could not be saved. Please try again.");
        }
        removeIfTheTransactionRollsBack(target);
        String contentType = switch (kind) {
            case "pdf" -> "application/pdf";
            case "png" -> "image/png";
            default -> "image/jpeg";
        };
        return new StoredFile(cleanName(file.getOriginalFilename()), relative, contentType, file.getSize());
    }

    private void removeIfTheTransactionRollsBack(Path target) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                if (status != STATUS_COMMITTED) {
                    try {
                        Files.deleteIfExists(target);
                    } catch (IOException e) {
                        log.warn("Could not remove an orphan chargeback file {}", target, e);
                    }
                }
            }
        });
    }

    /** The file on disk for a stored path; refuses anything that would leave the storage folder. */
    public Path resolve(String storedPath) {
        Path p = root.resolve(storedPath == null ? "" : storedPath).normalize();
        if (!p.startsWith(root) || !Files.isRegularFile(p)) {
            throw ChargebackApiException.notFound("The file is not available.");
        }
        return p;
    }

    public Resource load(String storedPath) {
        return new FileSystemResource(resolve(storedPath));
    }

    static String cleanName(String original) {
        String n = original == null ? "file" : original;
        int slash = Math.max(n.lastIndexOf('/'), n.lastIndexOf('\\'));
        if (slash >= 0) {
            n = n.substring(slash + 1);
        }
        n = n.replaceAll("[^A-Za-z0-9._ ()\\-]", "_").trim();
        if (n.isEmpty()) {
            n = "file";
        }
        return n.length() > 150 ? n.substring(n.length() - 150) : n;
    }

    private static String extensionOf(String name) {
        int dot = name.lastIndexOf('.');
        return dot < 0 ? "" : name.substring(dot + 1).toLowerCase(Locale.ROOT);
    }
}
