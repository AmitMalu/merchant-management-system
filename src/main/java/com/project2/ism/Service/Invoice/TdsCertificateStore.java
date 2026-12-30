package com.project2.ism.Service.Invoice;

import com.project2.ism.Exception.InvoiceApiException;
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
import java.util.UUID;

/**
 * TDS certificate PDFs. They are kept OUTSIDE the "uploads" folder, so the general file download cannot reach them:
 * the only way to read one is through the TDS endpoint.
 */
@Component
public class TdsCertificateStore {

    private static final Logger log = LoggerFactory.getLogger(TdsCertificateStore.class);
    private static final long MAX_BYTES = 5L * 1024 * 1024;

    private final Path root;

    public TdsCertificateStore(@Value("${tds.certificate-dir:tds-certificates}") String dir) {
        this.root = Paths.get(dir).toAbsolutePath().normalize();
    }

    /** Saves a PDF and returns its path inside the store. Removed again if the database change does not commit. */
    public String save(Long franchiseId, MultipartFile file) {
        if (file.getSize() > MAX_BYTES) {
            throw InvoiceApiException.badRequest("The certificate can be at most 5 MB.");
        }
        try (InputStream in = file.getInputStream()) {
            byte[] head = in.readNBytes(4);
            if (head.length < 4 || head[0] != '%' || head[1] != 'P' || head[2] != 'D' || head[3] != 'F') {
                throw InvoiceApiException.badRequest("Attach the certificate as a PDF file.");
            }
        } catch (IOException e) {
            throw InvoiceApiException.badRequest("The file could not be read.");
        }
        String relative = franchiseId + "/" + UUID.randomUUID() + ".pdf";
        Path target = root.resolve(relative).normalize();
        try {
            Files.createDirectories(target.getParent());
            try (InputStream in = file.getInputStream()) {
                Files.copy(in, target);
            }
        } catch (IOException e) {
            log.error("Could not store a TDS certificate for franchise {}", franchiseId, e);
            throw new IllegalStateException("The file could not be saved. Please try again.");
        }
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCompletion(int status) {
                    if (status != STATUS_COMMITTED) {
                        try {
                            Files.deleteIfExists(target);
                        } catch (IOException e) {
                            log.warn("Could not remove an orphan TDS certificate {}", target, e);
                        }
                    }
                }
            });
        }
        return relative;
    }

    public Resource load(String relative) {
        Path p = root.resolve(relative == null ? "" : relative).normalize();
        if (!p.startsWith(root) || !Files.isRegularFile(p)) {
            throw InvoiceApiException.notFound("The file is not available.");
        }
        return new FileSystemResource(p);
    }
}
