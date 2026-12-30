package com.project2.ism.Service.Invoice;

import com.project2.ism.DTO.Invoice.InvoiceDtos.*;
import com.project2.ism.Exception.InvoiceApiException;
import com.project2.ism.Model.Bbps.BbpsTransaction;
import com.project2.ism.Model.ContactPerson;
import com.project2.ism.Model.CreditCard.CreditCardBillTransaction;
import com.project2.ism.Model.FranchiseTransactionDetails;
import com.project2.ism.Model.Invoice.*;
import com.project2.ism.Model.MerchantTransactionDetails;
import com.project2.ism.Model.Payout.PayoutTransaction;
import com.project2.ism.Model.Taxes;
import com.project2.ism.Model.Users.Franchise;
import com.project2.ism.Model.Users.Merchant;
import com.project2.ism.Repository.*;
import com.project2.ism.Service.WalletAdjustmentService;
import jakarta.persistence.EntityManager;
import org.hibernate.SessionFactory;
import org.hibernate.boot.MetadataSources;
import org.hibernate.boot.registry.StandardServiceRegistry;
import org.hibernate.boot.registry.StandardServiceRegistryBuilder;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.data.jpa.repository.support.JpaRepositoryFactory;
import org.springframework.mock.web.MockMultipartFile;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.util.Base64;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * Invoices against a REAL database (in-memory H2) with the real repositories and queries. Skipped when H2 is not on
 * the test classpath; to run it:
 * ./mvnw test -Dtest=InvoiceDatabaseTest -Dmaven.test.additionalClasspath=<path to h2-2.3.232.jar>
 */
class InvoiceDatabaseTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 28);
    private static final LocalDateTime NOVEMBER = LocalDateTime.of(2026, 11, 15, 12, 0);

    private static StandardServiceRegistry registry;
    private static SessionFactory sessionFactory;

    private Long merchantId;
    private Long franchiseId;

    @BeforeAll
    static void boot() {
        boolean h2 = true;
        try {
            Class.forName("org.h2.Driver");
        } catch (ClassNotFoundException e) {
            h2 = false;
        }
        Assumptions.assumeTrue(h2, "H2 is not on the test classpath: the real-database test is skipped");
        registry = new StandardServiceRegistryBuilder()
                .applySetting("hibernate.dialect", "org.hibernate.dialect.H2Dialect")
                .applySetting("jakarta.persistence.jdbc.driver", "org.h2.Driver")
                .applySetting("jakarta.persistence.jdbc.url", "jdbc:h2:mem:invoice;MODE=MySQL;DB_CLOSE_DELAY=-1")
                .applySetting("jakarta.persistence.jdbc.user", "sa")
                .applySetting("jakarta.persistence.jdbc.password", "")
                .applySetting("hibernate.hbm2ddl.auto", "create-drop")
                .build();
        MetadataSources sources = new MetadataSources(registry);
        for (Class<?> type : List.of(Invoice.class, InvoiceLine.class, InvoiceSettings.class, InvoiceSequence.class,
                InvoiceNote.class, Taxes.class, Merchant.class, Franchise.class, MerchantTransactionDetails.class,
                PayoutTransaction.class, CreditCardBillTransaction.class, BbpsTransaction.class,
                FranchiseTransactionDetails.class, TdsRecord.class)) {
            sources.addAnnotatedClass(type);
        }
        sessionFactory = sources.buildMetadata().buildSessionFactory();
    }

    @AfterAll
    static void shutDown() {
        if (sessionFactory != null) {
            sessionFactory.close();
        }
        if (registry != null) {
            StandardServiceRegistryBuilder.destroy(registry);
        }
    }

    @BeforeEach
    void seed() {
        inTx(em -> {
            for (String entity : List.of("TdsRecord", "FranchiseTransactionDetails", "InvoiceNote", "InvoiceLine", "Invoice", "InvoiceSettings", "InvoiceSequence",
                    "MerchantTransactionDetails", "PayoutTransaction", "CreditCardBillTransaction",
                    "BbpsTransaction", "Merchant", "Franchise")) {
                em.createQuery("delete from " + entity).executeUpdate();
            }
            return null;
        });
        inTx(em -> {
            Merchant m = new Merchant();
            m.setBusinessName("Shop One");
            m.setLegalName("Shop One Pvt Ltd");
            m.setBusinessType("RETAIL");
            m.setAddress("1 Main Road, Kolkata");
            m.setPanNumber("ABCDE1234F");
            m.setGstNumber("19ABCDE1234F1Z5");
            m.setContactPerson(contact("owner@shop.example"));
            em.persist(m);
            merchantId = m.getId();

            Franchise f = new Franchise();
            f.setFranchiseName("North Franchise");
            f.setLegalName("North Franchise LLP");
            f.setBusinessType("RETAIL");
            f.setAddress("2 Hill Road, Mumbai");
            f.setPanNumber("FGHIJ5678K");
            f.setGstNumber("27FGHIJ5678K1Z2");
            f.setContactPerson(contact("owner@north.example"));
            em.persist(f);
            franchiseId = f.getId();
            return null;
        });
    }

    @Test
    void aMerchantMonth_listsOnlyWhatWasReallyCharged() {
        settlement("10.00", NOVEMBER, "SETTLED", "Settlement");
        settlement("15.00", NOVEMBER, "SETTLED", "Settlement");
        settlement("99.00", NOVEMBER.plusMonths(1), "SETTLED", "Settlement");   // next month
        settlement("99.00", NOVEMBER, "SETTLED", "Payout");                     // a ledger row of another kind
        payout("MERCHANT", merchantId, "5.90", PayoutTransaction.PayoutStatus.SUCCESS, NOVEMBER);
        payout("MERCHANT", merchantId, "77.00", PayoutTransaction.PayoutStatus.FAILED, NOVEMBER);   // refunded
        payout("FRANCHISE", merchantId, "88.00", PayoutTransaction.PayoutStatus.SUCCESS, NOVEMBER); // not a merchant

        Preview preview = inTx(em -> serviceOn(em).preview("MERCHANT", merchantId, "2026-11"));

        assertEquals(List.of("TRANSACTION", "PAYOUT"), preview.lines().stream().map(Line::serviceType).toList());
        assertEquals(2, preview.lines().get(0).count());
        assertEquals(new BigDecimal("25.00"), preview.lines().get(0).total());
        assertEquals(new BigDecimal("30.90"), preview.totals().total());
        assertEquals(preview.totals().total(),
                preview.totals().taxable().add(preview.totals().cgst()).add(preview.totals().sgst()));
        assertTrue(preview.canCreate());
    }

    @Test
    void draftThenIssue_numbersTheInvoicesInOrder() {
        settings("19AAAAA0000A1Z5", "997159");
        settlement("118.00", NOVEMBER, "SETTLED", "Settlement");
        payout("FRANCHISE", franchiseId, "59.00", PayoutTransaction.PayoutStatus.SUCCESS, NOVEMBER);

        Detail draft = inTx(em -> serviceOn(em).createDraft(request("MERCHANT", merchantId, "2026-11"), "a@b.test"));
        assertEquals("DRAFT", draft.status());
        assertNull(draft.invoiceNumber());
        assertEquals(List.of(), draft.blockers());

        Detail issued = inTx(em -> serviceOn(em).issue(draft.id(), "a@b.test"));
        assertEquals("UP/26-27/000001", issued.invoiceNumber());
        assertEquals(TODAY, issued.invoiceDate());
        assertEquals(new BigDecimal("118.00"), issued.totals().total());
        assertEquals(new BigDecimal("100.00"), issued.totals().taxable());

        Detail second = inTx(em -> serviceOn(em).createDraft(request("FRANCHISE", franchiseId, "2026-11"), "a@b.test"));
        Detail secondIssued = inTx(em -> serviceOn(em).issue(second.id(), "a@b.test"));
        assertEquals("UP/26-27/000002", secondIssued.invoiceNumber());
        assertEquals(new BigDecimal("9.00"), secondIssued.totals().igst(), "another state: IGST");
        assertEquals("27", secondIssued.placeOfSupplyCode());

        Summary summary = inTx(em -> serviceOn(em).summary());
        assertEquals(2, summary.issuedCount());
        assertEquals(new BigDecimal("177.00"), summary.issuedTotal());
        assertEquals(new BigDecimal("27.00"), summary.issuedGst());
        assertEquals(0, summary.draftCount());
    }

    @Test
    void anIssuedInvoiceIsFinal() {
        settings("19AAAAA0000A1Z5", "997159");
        settlement("118.00", NOVEMBER, "SETTLED", "Settlement");
        Detail draft = inTx(em -> serviceOn(em).createDraft(request("MERCHANT", merchantId, "2026-11"), "a"));
        inTx(em -> serviceOn(em).issue(draft.id(), "a"));

        assertThrows(InvoiceApiException.class, () -> inTx(em -> serviceOn(em).issue(draft.id(), "a")));
        assertThrows(InvoiceApiException.class, () -> inTx(em -> {
            serviceOn(em).deleteDraft(draft.id(), "a");
            return null;
        }));
        assertThrows(InvoiceApiException.class,
                () -> inTx(em -> serviceOn(em).createDraft(request("MERCHANT", merchantId, "2026-11"), "a")));
    }

    @Test
    void theAmountsAreWorkedOutAgainWhenIssuing() {
        settings("19AAAAA0000A1Z5", "997159");
        settlement("100.00", NOVEMBER, "SETTLED", "Settlement");
        Detail draft = inTx(em -> serviceOn(em).createDraft(request("MERCHANT", merchantId, "2026-11"), "a"));
        payout("MERCHANT", merchantId, "18.00", PayoutTransaction.PayoutStatus.SUCCESS, NOVEMBER);

        Detail issued = inTx(em -> serviceOn(em).issue(draft.id(), "a"));

        assertEquals(new BigDecimal("118.00"), issued.totals().total());
        assertEquals(2, issued.lines().size());
    }

    @Test
    void itIsNotIssuedWithoutCompanyDetails_beforeTheMonthEnds_orWithPendingPayouts() {
        settlement("10.00", LocalDateTime.of(2026, 12, 5, 10, 0), "SETTLED", "Settlement");
        payout("MERCHANT", merchantId, "5.00", PayoutTransaction.PayoutStatus.PENDING,
                LocalDateTime.of(2026, 12, 6, 10, 0));
        Detail draft = inTx(em -> serviceOn(em).createDraft(request("MERCHANT", merchantId, "2026-12"), "a"));

        assertEquals(3, draft.blockers().size(), draft.blockers().toString());
        assertThrows(InvoiceApiException.class, () -> inTx(em -> serviceOn(em).issue(draft.id(), "a")));
        inTx(em -> {
            serviceOn(em).deleteDraft(draft.id(), "a");
            return null;
        });
        assertEquals(0, inTx(em -> serviceOn(em).list(null, null, null, null, 0, 20)).total());
    }

    @Test
    void theListFiltersWork() {
        settlement("10.00", NOVEMBER, "SETTLED", "Settlement");
        inTx(em -> serviceOn(em).createDraft(request("MERCHANT", merchantId, "2026-11"), "a"));

        assertEquals(1, inTx(em -> serviceOn(em).list(InvoiceStatus.DRAFT, "merchant", "2026-11", "shop", 0, 20)).total());
        assertEquals(0, inTx(em -> serviceOn(em).list(InvoiceStatus.ISSUED, null, null, null, 0, 20)).total());
        assertEquals(0, inTx(em -> serviceOn(em).list(null, "FRANCHISE", null, null, 0, 20)).total());
        assertEquals("Shop One", inTx(em -> serviceOn(em).customers("MERCHANT")).get(0).name());
        assertEquals("North Franchise", inTx(em -> serviceOn(em).customers("FRANCHISE")).get(0).name());
    }

    @Test
    void badSettingsAreRefused() {
        assertThrows(InvoiceApiException.class, () -> inTx(em -> settingsOn(em).save(
                new SettingsRequest("Name", "Address", "WRONG", "997159", "UP", null), "a")));
        assertThrows(InvoiceApiException.class, () -> inTx(em -> settingsOn(em).save(
                new SettingsRequest("Name", "Address", "", "", "TOOLONG", null), "a")));
        SettingsView view = inTx(em -> settingsOn(em).view());
        assertFalse(view.ready());
        assertEquals(List.of("Company GSTIN"), view.missing());
        assertEquals(new BigDecimal("18"), view.gstRate());
    }

    @Test
    void aCustomerSeesOnlyItsOwnIssuedInvoices_withoutStaffNames() {
        settings("19AAAAA0000A1Z5", "997159");
        settlement("118.00", NOVEMBER, "SETTLED", "Settlement");
        payout("FRANCHISE", franchiseId, "59.00", PayoutTransaction.PayoutStatus.SUCCESS, NOVEMBER);
        Detail mine = inTx(em -> serviceOn(em).createDraft(request("MERCHANT", merchantId, "2026-11"), "staff@b.test"));

        // a draft is not shown to the customer
        assertEquals(0, inTx(em -> serviceOn(em).myList("MERCHANT", merchantId, 0, 20)).total());
        assertThrows(InvoiceApiException.class,
                () -> inTx(em -> serviceOn(em).myInvoice("MERCHANT", merchantId, mine.id())));

        inTx(em -> serviceOn(em).issue(mine.id(), "staff@b.test"));
        Detail other = inTx(em -> serviceOn(em).createDraft(request("FRANCHISE", franchiseId, "2026-11"), "staff@b.test"));
        inTx(em -> serviceOn(em).issue(other.id(), "staff@b.test"));

        Page list = inTx(em -> serviceOn(em).myList("MERCHANT", merchantId, 0, 20));
        assertEquals(1, list.total());
        assertEquals(mine.id(), list.items().get(0).id());

        Detail seen = inTx(em -> serviceOn(em).myInvoice("MERCHANT", merchantId, mine.id()));
        assertEquals("UP/26-27/000001", seen.invoiceNumber());
        assertNull(seen.createdBy());
        assertNull(seen.issuedBy());

        // somebody else's invoice, also when a franchise happens to have the same id number as the merchant
        assertThrows(InvoiceApiException.class,
                () -> inTx(em -> serviceOn(em).myInvoice("MERCHANT", merchantId, other.id())));
        assertThrows(InvoiceApiException.class,
                () -> inTx(em -> serviceOn(em).myInvoice("FRANCHISE", merchantId, mine.id())));
        assertThrows(InvoiceApiException.class,
                () -> inTx(em -> serviceOn(em).myInvoice("MERCHANT", merchantId + 1000, mine.id())));
    }

    // ------------------------------------------------------------------------------------ credit and debit notes

    @Test
    void aCreditNoteIsNumbered_splitLikeTheInvoice_andCappedAtTheInvoiceAmount() {
        Detail invoice = issuedMerchantInvoice("118.00");
        WalletAdjustmentService wallet = mock(WalletAdjustmentService.class);

        Note first = inTx(em -> notesOn(em, wallet).create(invoice.id(), note("CREDIT", "59.00", false, "r1"), "a", false));
        assertEquals("CN/26-27/000001", first.noteNumber());
        assertEquals(new BigDecimal("50.00"), first.taxable());
        assertEquals(new BigDecimal("4.50"), first.cgst());
        assertFalse(first.walletReturned());

        assertThrows(InvoiceApiException.class, () -> inTx(em -> notesOn(em, wallet)
                .create(invoice.id(), note("CREDIT", "59.01", false, "r2"), "a", false)));

        Note debit = inTx(em -> notesOn(em, wallet).create(invoice.id(), note("DEBIT", "10", false, "r3"), "a", false));
        assertEquals("DN/26-27/000001", debit.noteNumber(), "debit notes have their own series");
        NotePreview preview = inTx(em -> notesOn(em, wallet)
                .preview(invoice.id(), "CREDIT", new BigDecimal("69.00"), false));
        assertEquals(new BigDecimal("69.00"), preview.creditable(), "a debit note raises what can be credited");
        assertEquals(new BigDecimal("0.00"), preview.netAfter());
        verifyNoInteractions(wallet);

        assertEquals(2, inTx(em -> serviceOn(em).get(invoice.id())).notes().size());
        Detail forCustomer = inTx(em -> serviceOn(em).myInvoice("MERCHANT", merchantId, invoice.id()));
        assertEquals(2, forCustomer.notes().size());
        assertNull(forCustomer.notes().get(0).createdBy());
        assertEquals(1, inTx(em -> notesOn(em, wallet).list(InvoiceNoteType.CREDIT, "shop", 0, 20)).total());
    }

    @Test
    void theWalletIsCreditedOnceEvenIfTheRequestIsSentTwice() {
        Detail invoice = issuedMerchantInvoice("118.00");
        WalletAdjustmentService wallet = mock(WalletAdjustmentService.class);

        Note first = inTx(em -> notesOn(em, wallet).create(invoice.id(), note("CREDIT", "20", true, "same"), "a", true));
        Note again = inTx(em -> notesOn(em, wallet).create(invoice.id(), note("CREDIT", "20", true, "same"), "a", true));

        assertTrue(first.walletReturned());
        assertEquals(first.noteNumber(), again.noteNumber());
        verify(wallet, times(1)).adjustMerchantWallet(merchantId, "CREDIT", new BigDecimal("20.00"),
                "Credit note CN/26-27/000001 for invoice UP/26-27/000001");
        verifyNoMoreInteractions(wallet);
    }

    @Test
    void theWalletNeedsThePermission_andACreditNote() {
        Detail invoice = issuedMerchantInvoice("118.00");
        WalletAdjustmentService wallet = mock(WalletAdjustmentService.class);

        assertThrows(InvoiceApiException.class, () -> inTx(em -> notesOn(em, wallet)
                .create(invoice.id(), note("CREDIT", "20", true, "r1"), "a", false)));
        assertThrows(InvoiceApiException.class, () -> inTx(em -> notesOn(em, wallet)
                .create(invoice.id(), note("DEBIT", "20", true, "r2"), "a", true)));
        verifyNoInteractions(wallet);
        assertEquals(0, inTx(em -> notesOn(em, wallet).list(null, null, 0, 20)).total());
    }

    @Test
    void ifTheWalletCreditFails_noNoteIsKeptAndItsNumberIsNotUsed() {
        Detail invoice = issuedMerchantInvoice("118.00");
        WalletAdjustmentService broken = mock(WalletAdjustmentService.class);
        doThrow(new RuntimeException("wallet down")).when(broken)
                .adjustMerchantWallet(any(), any(), any(), any());

        assertThrows(RuntimeException.class, () -> inTx(em -> notesOn(em, broken)
                .create(invoice.id(), note("CREDIT", "20", true, "r1"), "a", true)));

        WalletAdjustmentService wallet = mock(WalletAdjustmentService.class);
        assertEquals(0, inTx(em -> notesOn(em, wallet).list(null, null, 0, 20)).total());
        Note next = inTx(em -> notesOn(em, wallet).create(invoice.id(), note("CREDIT", "20", false, "r2"), "a", false));
        assertEquals("CN/26-27/000001", next.noteNumber());
    }

    @Test
    void notesAreOnlyForIssuedInvoices_andNeedAnAmountAndReason() {
        settlement("118.00", NOVEMBER, "SETTLED", "Settlement");
        Detail draft = inTx(em -> serviceOn(em).createDraft(request("MERCHANT", merchantId, "2026-11"), "a"));
        WalletAdjustmentService wallet = mock(WalletAdjustmentService.class);

        assertThrows(InvoiceApiException.class, () -> inTx(em -> notesOn(em, wallet)
                .create(draft.id(), note("CREDIT", "10", false, "r1"), "a", false)));
        for (String bad : List.of("0", "-5", "1.001")) {
            assertThrows(InvoiceApiException.class, () -> inTx(em -> notesOn(em, wallet)
                    .create(draft.id(), note("CREDIT", bad, false, "r2"), "a", false)), bad);
        }
        assertThrows(InvoiceApiException.class, () -> inTx(em -> notesOn(em, wallet)
                .create(draft.id(), new NoteRequest("CREDIT", BigDecimal.TEN, " ", false, "r3"), "a", false)));
    }

    // ------------------------------------------------------------------------------------ plumbing

    private Detail issuedMerchantInvoice(String amount) {
        settings("19AAAAA0000A1Z5", "997159");
        settlement(amount, NOVEMBER, "SETTLED", "Settlement");
        Detail draft = inTx(em -> serviceOn(em).createDraft(request("MERCHANT", merchantId, "2026-11"), "a"));
        return inTx(em -> serviceOn(em).issue(draft.id(), "a"));
    }

    private static NoteRequest note(String type, String amount, boolean toWallet, String requestId) {
        return new NoteRequest(type, new BigDecimal(amount), "Wrong charge", toWallet, requestId);
    }

    private static InvoiceNoteService notesOn(EntityManager em, WalletAdjustmentService wallet) {
        return new InvoiceNoteService(repo(em, InvoiceNoteRepository.class), repo(em, InvoiceRepository.class),
                repo(em, InvoiceSequenceRepository.class), wallet) {
            @Override
            LocalDate today() {
                return TODAY;
            }
        };
    }


    private static ContactPerson contact(String email) {
        ContactPerson c = new ContactPerson();
        c.setName("Owner");
        c.setPhoneNumber("9876543210");
        c.setEmail(email);
        return c;
    }

    private static CreateRequest request(String type, Long id, String period) {
        return new CreateRequest(type, id, period);
    }

    private void settings(String gstin, String sac) {
        inTx(em -> settingsOn(em).save(new SettingsRequest("Our Company", "Our Address", gstin, sac, "UP", null), "a"));
    }

    @Test
    void gstSummary_netsCreditNotes_andListsWhatIsNotInvoiced() {
        settings("19AAAAA0000A1Z5", "997159");
        settlement("118.00", NOVEMBER, "SETTLED", "Settlement");
        payout("FRANCHISE", franchiseId, "59.00", PayoutTransaction.PayoutStatus.SUCCESS, NOVEMBER);

        Uninvoiced before = inTx(em -> taxOn(em).uninvoiced("2026-11"));
        assertEquals(new BigDecimal("177.00"), before.total());

        Detail draft = inTx(em -> serviceOn(em).createDraft(request("MERCHANT", merchantId, "2026-11"), "a"));
        inTx(em -> serviceOn(em).createDraft(request("FRANCHISE", franchiseId, "2026-11"), "a"));
        inTx(em -> serviceOn(em).issue(draft.id(), "a"));
        WalletAdjustmentService wallet = mock(WalletAdjustmentService.class);
        inTx(em -> notesOn(em, wallet).create(draft.id(), note("CREDIT", "59.00", false, "gst"), "a", false));

        TaxSummary summary = inTx(em -> taxOn(em).summary(TODAY.withDayOfMonth(1), TODAY));
        assertEquals(List.of("CREDIT", "INVOICE"), summary.documents().stream().map(TaxDocument::type).toList(),
                "the draft is not part of a return");
        assertEquals(new BigDecimal("50.00"), summary.taxableRevenue());
        assertEquals(new BigDecimal("18.00"), summary.grossGst());
        assertEquals(new BigDecimal("9.00"), summary.creditReversals());
        assertEquals(new BigDecimal("9.00"), summary.netGst());
        assertEquals(new BigDecimal("4.50"), summary.cgst());
        assertEquals(new BigDecimal("4.50"), summary.sgst());

        Uninvoiced after = inTx(em -> taxOn(em).uninvoiced("2026-11"));
        assertEquals(1, after.customers().size());
        assertEquals("North Franchise", after.customers().get(0).name());
        assertTrue(after.customers().get(0).draft(), "a draft is not an invoice yet");
        assertEquals(new BigDecimal("59.00"), after.total());
    }

    @Test
    void tds_startsOnceTheYearCrossesTheLimit_andCatchesUp(@TempDir Path dir) {
        commission("999.00", LocalDateTime.of(2026, 3, 20, 10, 0));     // previous financial year
        commission("8000.00", LocalDateTime.of(2026, 4, 10, 10, 0));
        commission("9000.00", LocalDateTime.of(2026, 5, 10, 10, 0));
        commission("5000.00", LocalDateTime.of(2026, 6, 10, 10, 0));
        commission("1000.00", LocalDateTime.of(2026, 7, 10, 10, 0));
        commission("100.00", LocalDateTime.of(2026, 12, 10, 10, 0));    // the running month

        TdsRegister register = inTx(em -> tdsOn(em, dir).register(2026));
        assertEquals(List.of("2026-12", "2026-07", "2026-06", "2026-05", "2026-04"),
                register.rows().stream().map(TdsRow::period).toList());
        assertEquals(List.of("PENDING", "PENDING", "PENDING", "INCLUDED_LATER", "INCLUDED_LATER"),
                register.rows().stream().map(TdsRow::status).toList());
        assertEquals(new BigDecimal("440.00"), register.rows().get(2).tdsDue(), "2% of all 22,000");
        assertEquals(new BigDecimal("20.00"), register.rows().get(1).tdsDue());

        assertThrows(InvoiceApiException.class,
                () -> inTx(em -> { tdsOn(em, dir).markDeducted(franchiseId, "2026-12", null, "a"); return null; }),
                "the month is not over");
        assertThrows(InvoiceApiException.class,
                () -> inTx(em -> { tdsOn(em, dir).markDeducted(franchiseId, "2026-04", null, "a"); return null; }),
                "nothing is due in April");

        inTx(em -> { tdsOn(em, dir).markDeducted(franchiseId, "2026-06",
                new TdsDeductRequest(LocalDate.of(2026, 7, 5), "CHALLAN-1"), "a"); return null; });
        assertThrows(InvoiceApiException.class,
                () -> inTx(em -> { tdsOn(em, dir).markDeducted(franchiseId, "2026-06", null, "a"); return null; }));
        TdsRow june = inTx(em -> tdsOn(em, dir).register(2026)).rows().get(2);
        assertEquals("DEDUCTED", june.status());
        assertEquals(new BigDecimal("440.00"), june.recordedTds());

        MockMultipartFile notPdf = new MockMultipartFile("file", "a.pdf", "application/pdf", "hello".getBytes());
        assertThrows(InvoiceApiException.class,
                () -> inTx(em -> { tdsOn(em, dir).certificate(franchiseId, "2026-06", "C1", notPdf, "a"); return null; }));
        MockMultipartFile pdf = new MockMultipartFile("file", "a.pdf", "application/pdf", "%PDF-1.4".getBytes());
        inTx(em -> { tdsOn(em, dir).certificate(franchiseId, "2026-06", "C1", pdf, "a"); return null; });

        TdsRow done = inTx(em -> tdsOn(em, dir).register(2026)).rows().get(2);
        assertEquals("CERTIFICATE", done.status());
        assertTrue(done.hasFile());
        assertTrue(inTx(em -> tdsOn(em, dir).download(franchiseId, "2026-06")).file().exists());
        assertThrows(InvoiceApiException.class,
                () -> inTx(em -> { tdsOn(em, dir).undo(franchiseId, "2026-06", "a"); return null; }),
                "not after the certificate");
    }

    @Test
    void tds_belowTheLimitNothingIsDue_andWithoutAPanTheRateIsHigher(@TempDir Path dir) {
        commission("20000.00", LocalDateTime.of(2026, 4, 10, 10, 0));
        TdsRow atLimit = inTx(em -> tdsOn(em, dir).register(2026)).rows().get(0);
        assertEquals("BELOW_LIMIT", atLimit.status());
        assertEquals(new BigDecimal("0.00"), atLimit.tdsDue());

        commission("1.00", LocalDateTime.of(2026, 5, 10, 10, 0));
        // old rows can hold a bad PAN; a normal save would refuse it, so it is written directly
        inTx(em -> em.createQuery("update Franchise f set f.panNumber = 'NOTAPAN'").executeUpdate());
        TdsRow may = inTx(em -> tdsOn(em, dir).register(2026)).rows().get(0);
        assertNull(may.pan());
        assertEquals(new BigDecimal("4000.20"), may.tdsDue(), "20% of all 20,001");
    }

    @Test
    void theLogo_isResized_keptUntilRemoved_andShownOnInvoices() throws Exception {
        settings("19AAAAA0000A1Z5", "997158");
        settlement("118.00", NOVEMBER, "SETTLED", "Settlement");

        SettingsView saved = saveLogo(dataUrl("png", 1200, 300));
        BufferedImage stored = ImageIO.read(new ByteArrayInputStream(
                Base64.getDecoder().decode(saved.logo().substring(saved.logo().indexOf(',') + 1))));
        assertEquals(600, stored.getWidth());
        assertEquals(150, stored.getHeight());
        assertEquals(saved.logo(), saveLogo(null).logo(), "saving the other fields keeps the logo");

        Detail draft = inTx(em -> serviceOn(em).createDraft(request("MERCHANT", merchantId, "2026-11"), "a"));
        inTx(em -> serviceOn(em).issue(draft.id(), "a"));
        assertEquals(saved.logo(), inTx(em -> serviceOn(em).myInvoice("MERCHANT", merchantId, draft.id())).logo());

        assertTrue(saveLogo(dataUrl("jpeg", 100, 100)).logo().startsWith("data:image/png"));
        assertNull(saveLogo("").logo());

        assertThrows(InvoiceApiException.class, () -> saveLogo("data:image/png;base64,aGVsbG8="), "not a picture");
        assertThrows(InvoiceApiException.class, () -> saveLogo("data:image/svg+xml;base64,PHN2Zy8+"));
        String tooWide = dataUrl("png", 4001, 1);
        assertThrows(InvoiceApiException.class, () -> saveLogo(tooWide));
    }

    private SettingsView saveLogo(String logo) {
        return inTx(em -> settingsOn(em).save(
                new SettingsRequest("Name", "Address", "19AAAAA0000A1Z5", "997158", "UP", logo), "a"));
    }

    private static String dataUrl(String format, int width, int height) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB), format, bytes);
        return "data:image/" + format + ";base64," + Base64.getEncoder().encodeToString(bytes.toByteArray());
    }

    private void commission(String amount, LocalDateTime at) {
        inTx(em -> {
            FranchiseTransactionDetails row = new FranchiseTransactionDetails();
            row.setFranchise(em.find(Franchise.class, franchiseId));
            row.setNetAmount(new BigDecimal(amount));
            row.setAmount(new BigDecimal("1000000.00"));
            row.setTranStatus("SETTLED");
            row.setService("COMMISSION");
            row.setUpdatedDateAndTimeOfTransaction(at);
            em.persist(row);
            return null;
        });
    }

    private static TaxSummaryService taxOn(EntityManager em) {
        return new TaxSummaryService(repo(em, InvoiceRepository.class), repo(em, InvoiceNoteRepository.class),
                repo(em, InvoiceChargeRepository.class));
    }

    private static TdsService tdsOn(EntityManager em, Path dir) {
        return new TdsService(repo(em, TdsRecordRepository.class), repo(em, TaxesRepository.class),
                new TdsCertificateStore(dir.toString())) {
            @Override
            LocalDate today() {
                return TODAY;
            }
        };
    }

    private void settlement(String fee, LocalDateTime at, String status, String service) {
        inTx(em -> {
            MerchantTransactionDetails row = new MerchantTransactionDetails();
            row.setMerchant(em.find(Merchant.class, merchantId));
            row.setGrossCharge(new BigDecimal(fee));
            row.setCharge(new BigDecimal(fee));
            row.setAmount(new BigDecimal("1000.00"));
            row.setTranStatus(status);
            row.setService(service);
            row.setUpdatedDateAndTimeOfTransaction(at);
            em.persist(row);
            return null;
        });
    }

    private void payout(String type, Long customerId, String charge, PayoutTransaction.PayoutStatus status,
                        LocalDateTime at) {
        inTx(em -> {
            PayoutTransaction p = new PayoutTransaction();
            p.setMerchantRefId("T" + System.nanoTime());
            p.setInitiatorType(type);
            p.setInitiatorId(customerId);
            p.setAmount(new BigDecimal("500.00"));
            p.setCharges(new BigDecimal(charge));
            p.setTotalDeducted(new BigDecimal("500.00"));
            p.setPaymentMode("IMPS");
            p.setPaymentPurpose("004");
            p.setBeneficiaryName("Person");
            p.setBeneficiaryAccountNumber("1234567890");
            p.setBeneficiaryIFSC("HDFC0000001");
            p.setBeneficiaryBank("HDFC");
            p.setBeneficiaryBankName("HDFC Bank");
            p.setBeneficiaryStateName("West Bengal");
            p.setBeneficiaryMobile("9999999999");
            p.setBeneficiaryLocation("19");
            p.setStatus(status);
            p.setVendorId(1L);
            em.persist(p);
            em.flush();
            // createdAt is set by the database layer on insert: move it to the date the test wants
            em.createQuery("update PayoutTransaction x set x.createdAt = :at where x.id = :id")
                    .setParameter("at", at).setParameter("id", p.getId()).executeUpdate();
            return null;
        });
    }

    private <T> T inTx(Function<EntityManager, T> work) {
        EntityManager em = sessionFactory.createEntityManager();
        try {
            em.getTransaction().begin();
            T result = work.apply(em);
            em.getTransaction().commit();
            return result;
        } catch (RuntimeException e) {
            if (em.getTransaction().isActive()) {
                em.getTransaction().rollback();
            }
            throw e;
        } finally {
            em.close();
        }
    }

    private static <R> R repo(EntityManager em, Class<R> type) {
        return new JpaRepositoryFactory(em).getRepository(type);
    }

    private static InvoiceSettingsService settingsOn(EntityManager em) {
        return new InvoiceSettingsService(repo(em, InvoiceSettingsRepository.class), repo(em, TaxesRepository.class));
    }

    /** The real Merchant and Franchise repositories have reports needing many more tables: only findById is used. */
    private static InvoiceService serviceOn(EntityManager em) {
        MerchantRepository merchants = mock(MerchantRepository.class);
        when(merchants.findById(any())).thenAnswer(i -> Optional.ofNullable(em.find(Merchant.class, i.getArgument(0))));
        FranchiseRepository franchises = mock(FranchiseRepository.class);
        when(franchises.findById(any()))
                .thenAnswer(i -> Optional.ofNullable(em.find(Franchise.class, i.getArgument(0))));
        return new InvoiceService(repo(em, InvoiceRepository.class), repo(em, InvoiceSequenceRepository.class),
                repo(em, InvoiceChargeRepository.class), settingsOn(em), merchants, franchises,
                repo(em, InvoiceNoteRepository.class)) {
            @Override
            LocalDate today() {
                return TODAY;
            }
        };
    }
}
