package com.project2.ism.Service.Chargeback;

import com.project2.ism.Exception.ChargebackApiException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockMultipartFile;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Proof files: only real PDF / JPG / PNG, within the limits, and never outside the storage folder. */
class ChargebackFileServiceTest {

    @TempDir
    Path tmp;

    private ChargebackFileService service;

    @BeforeEach
    void setUp() {
        service = new ChargebackFileService(tmp.toString(), 1024, 3);
    }

    private static MockMultipartFile file(String name, byte[] content) {
        return new MockMultipartFile("files", name, "application/octet-stream", content);
    }

    private static final byte[] PDF = "%PDF-1.7 hello".getBytes();
    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 0, 0};
    private static final byte[] JPG = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 0, 0, 0, 0};

    @Test
    void aRealPdfPngAndJpg_areStored_underTheCaseFolder_withAGeneratedName() throws Exception {
        List<ChargebackFileService.StoredFile> stored = service.storeAll(7L,
                List.of(file("a.pdf", PDF), file("b.PNG", PNG), file("c.jpeg", JPG)));

        assertEquals(3, stored.size());
        assertEquals("application/pdf", stored.get(0).contentType());
        assertEquals("image/png", stored.get(1).contentType());
        assertEquals("image/jpeg", stored.get(2).contentType());
        for (var f : stored) {
            assertTrue(f.storedPath().startsWith("7/"), f.storedPath());
            assertFalse(f.storedPath().contains(".."));
            assertTrue(Files.isRegularFile(service.resolve(f.storedPath())));
        }
        assertEquals("a.pdf", stored.get(0).originalName());
    }

    @Test
    void aRenamedProgram_isRefused_becauseTheContentDoesNotMatch() {
        ChargebackApiException e = assertThrows(ChargebackApiException.class,
                () -> service.storeAll(1L, List.of(file("invoice.pdf", "MZ\u0090 program".getBytes()))));
        assertTrue(e.getMessage().contains("not a real PDF"), e.getMessage());
    }

    @Test
    void aPdfNamedAsAPicture_isRefused() {
        assertThrows(ChargebackApiException.class, () -> service.storeAll(1L, List.of(file("photo.png", PDF))));
    }

    @Test
    void otherExtensions_areRefused_evenWithHarmlessContent() {
        for (String name : new String[]{"run.exe", "page.html", "script.js", "doc.docx", "noextension"}) {
            assertThrows(ChargebackApiException.class, () -> service.storeAll(1L, List.of(file(name, PDF))), name);
        }
    }

    @Test
    void aTooLargeFile_isRefused() {
        byte[] big = new byte[2000];
        System.arraycopy(PDF, 0, big, 0, PDF.length);
        ChargebackApiException e = assertThrows(ChargebackApiException.class, () -> service.storeAll(1L, List.of(file("big.pdf", big))));
        assertTrue(e.getMessage().contains("larger than"), e.getMessage());
    }

    @Test
    void tooManyFilesAtOnce_isRefused_andNothingIsStored() throws Exception {
        assertThrows(ChargebackApiException.class, () -> service.storeAll(1L,
                List.of(file("1.pdf", PDF), file("2.pdf", PDF), file("3.pdf", PDF), file("4.pdf", PDF))));
        assertFalse(Files.exists(tmp.resolve("1")));
    }

    @Test
    void ifOneFileIsBad_noneIsStored() {
        assertThrows(ChargebackApiException.class, () -> service.storeAll(2L, List.of(file("ok.pdf", PDF), file("bad.pdf", "nope".getBytes()))));
        assertFalse(Files.exists(tmp.resolve("2")), "nothing may be left behind");
    }

    @Test
    void aFileNameWithAPath_isOnlyALabel_theStoredNameIsGenerated() {
        var stored = service.storeAll(3L, List.of(file("../../etc/passwd.pdf", PDF))).get(0);
        assertEquals("passwd.pdf", stored.originalName());
        assertTrue(stored.storedPath().matches("3/[0-9a-f\\-]{36}\\.pdf"), stored.storedPath());
    }

    @Test
    void aPathOutsideTheStorageFolder_cannotBeOpened() throws Exception {
        Path outside = Files.createTempFile("outside", ".pdf");
        try {
            String relative = tmp.relativize(outside).toString().replace('\\', '/');
            assertThrows(ChargebackApiException.class, () -> service.resolve("../" + outside.getFileName()));
            assertThrows(ChargebackApiException.class, () -> service.resolve(relative));
            assertThrows(ChargebackApiException.class, () -> service.resolve(null));
        } finally {
            Files.deleteIfExists(outside);
        }
    }

    @Test
    void emptyOrMissingUploads_storeNothing() {
        assertTrue(service.storeAll(1L, null).isEmpty());
        assertTrue(service.storeAll(1L, List.of(file("empty.pdf", new byte[0]))).isEmpty());
    }

    @Test
    void cleanNameKeepsALabelThatIsSafeToShow() {
        assertEquals("a_b_.pdf", ChargebackFileService.cleanName("a<b>.pdf").replace("__", "_"));
        assertEquals("file", ChargebackFileService.cleanName("   "));
        assertEquals("file", ChargebackFileService.cleanName(null));
    }
}
