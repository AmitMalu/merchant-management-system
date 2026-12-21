package com.project2.ism.Service.Chargeback;

import com.project2.ism.DTO.Chargeback.ChargebackDtos.*;
import com.project2.ism.Exception.ChargebackApiException;
import com.project2.ism.Model.Chargeback.*;
import com.project2.ism.Model.InventoryTransactions.ProductSerialNumbers;
import com.project2.ism.Model.MerchantTransactionDetails;
import com.project2.ism.Model.MerchantWallet;
import com.project2.ism.Model.Users.Franchise;
import com.project2.ism.Model.Users.Merchant;
import com.project2.ism.Model.VendorTransactions;
import com.project2.ism.Repository.*;
import com.project2.ism.Service.Chargeback.ChargebackCallerResolver.Caller;
import com.project2.ism.util.DisputeHold;
import jakarta.persistence.EntityManager;
import org.hibernate.SessionFactory;
import org.hibernate.boot.MetadataSources;
import org.hibernate.boot.registry.StandardServiceRegistry;
import org.hibernate.boot.registry.StandardServiceRegistryBuilder;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.data.jpa.repository.support.JpaRepositoryFactory;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockMultipartFile;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.*;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * The chargeback flow against a REAL database (in-memory H2), with the real repositories, real SQL, real row locks and
 * real unique constraints. The unit tests use mocks; this is the proof that the pieces work together and that two people
 * acting at the same moment cannot move the money twice.
 *
 * Skipped automatically when H2 is not on the test classpath (see boot()).
 *
 * Only the pieces that are not about money are mocked: the transaction search (it needs the whole device model), the
 * emails, and the user lookups.
 */
class ChargebackDatabaseTest {

    private static final String REF = "TXN-9001";
    private static final Caller ADMIN = new Caller(1L, "admin@example.com", "Admin One", true, false);

    private static StandardServiceRegistry registry;
    private static SessionFactory sessionFactory;

    @TempDir
    Path files;

    private Long merchantId;

    @BeforeAll
    static void boot() {
        // The normal build has no in-memory database, so this test skips itself there. To run it, put the H2 jar on the
        // test classpath, for example: ./mvnw test -Dtest=ChargebackDatabaseTest -Dmaven.test.additionalClasspath=<path to h2-2.3.232.jar>
        boolean h2 = true;
        try {
            Class.forName("org.h2.Driver");
        } catch (ClassNotFoundException e) {
            h2 = false;
        }
        org.junit.jupiter.api.Assumptions.assumeTrue(h2, "H2 is not on the test classpath: the real-database test is skipped");
        registry = new StandardServiceRegistryBuilder()
                .applySetting("hibernate.dialect", "org.hibernate.dialect.H2Dialect")
                .applySetting("jakarta.persistence.jdbc.driver", "org.h2.Driver")
                .applySetting("jakarta.persistence.jdbc.url", "jdbc:h2:mem:chargeback;MODE=MySQL;LOCK_TIMEOUT=15000;DB_CLOSE_DELAY=-1")
                .applySetting("jakarta.persistence.jdbc.user", "sa")
                .applySetting("jakarta.persistence.jdbc.password", "")
                .applySetting("hibernate.hbm2ddl.auto", "create-drop")
                .build();
        sessionFactory = new MetadataSources(registry)
                .addAnnotatedClass(ChargebackCase.class)
                .addAnnotatedClass(ChargebackEvent.class)
                .addAnnotatedClass(ChargebackAttachment.class)
                .addAnnotatedClass(MerchantWallet.class)
                .addAnnotatedClass(MerchantTransactionDetails.class)
                .addAnnotatedClass(Merchant.class)
                .addAnnotatedClass(Franchise.class)
                .buildMetadata().buildSessionFactory();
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
            em.createNativeQuery("DELETE FROM chargeback_attachment").executeUpdate();
            em.createNativeQuery("DELETE FROM chargeback_event").executeUpdate();
            em.createNativeQuery("DELETE FROM chargeback_case").executeUpdate();
            em.createNativeQuery("DELETE FROM merchant_transaction_details").executeUpdate();
            em.createNativeQuery("DELETE FROM MerchantWallet").executeUpdate();
            em.createNativeQuery("DELETE FROM Merchant").executeUpdate();
            return null;
        });
        merchantId = inTx(em -> {
            Merchant m = new Merchant();
            m.setBusinessName("Shop One");
            m.setLegalName("Shop One Pvt Ltd");
            m.setBusinessType("RETAIL");
            m.setAddress("1 Main Road");
            m.setPanNumber("ABCDE1234F");
            com.project2.ism.Model.ContactPerson contact = new com.project2.ism.Model.ContactPerson();
            contact.setName("Owner One");
            contact.setPhoneNumber("9876543210");
            contact.setEmail("owner@shop.example");
            m.setContactPerson(contact);
            em.persist(m);
            MerchantWallet w = new MerchantWallet();
            w.setMerchant(m);
            w.setAvailableBalance(new BigDecimal("1000.00"));
            w.setCutOfAmount(BigDecimal.ZERO);
            w.setLastUpdatedAmount(BigDecimal.ZERO);
            w.setLastUpdatedAt(LocalDateTime.now());
            w.setTotalCash(BigDecimal.ZERO);
            w.setUsedCash(BigDecimal.ZERO);
            em.persist(w);
            return m.getId();
        });
    }

    // ------------------------------------------------------------------------------------ plumbing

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


    /**
     * The project's real MerchantRepository has reports that need most of the other tables, so this stands in for it with
     * the three calls the chargeback code makes, answered from the same database.
     */
    @SuppressWarnings("unchecked")
    private static MerchantRepository merchantsOn(EntityManager em) {
        MerchantRepository r = mock(MerchantRepository.class);
        when(r.findById(any())).thenAnswer(i -> Optional.ofNullable(em.find(Merchant.class, i.getArgument(0))));
        when(r.findAllById(any())).thenAnswer(i -> {
            List<Merchant> out = new ArrayList<>();
            for (Long id : (Iterable<Long>) i.getArgument(0)) {
                Merchant m = em.find(Merchant.class, id);
                if (m != null) {
                    out.add(m);
                }
            }
            return out;
        });
        return r;
    }

    /** Same idea for the ledger: a save is a real insert into the real table. */
    private static MerchantTransDetRepository ledgerOn(EntityManager em) {
        MerchantTransDetRepository r = mock(MerchantTransDetRepository.class);
        when(r.save(any(MerchantTransactionDetails.class))).thenAnswer(i -> {
            MerchantTransactionDetails row = i.getArgument(0);
            em.persist(row);
            return row;
        });
        return r;
    }

    private ChargebackService serviceOn(EntityManager em) {
        VendorTransactionsRepository vendorTxns = mock(VendorTransactionsRepository.class);
        VendorTransactions vt = new VendorTransactions();
        vt.setTransactionReferenceId(REF);
        vt.setMid("MID1");
        vt.setTid("TID1");
        vt.setRrn("RRN1");
        vt.setAmount(new BigDecimal("500.00"));
        vt.setDate(LocalDateTime.now().minusDays(7));
        when(vendorTxns.findByTransactionReferenceId(REF)).thenReturn(Optional.of(vt));

        MerchantRepository merchants = merchantsOn(em);
        ProductSerialsRepository serials = mock(ProductSerialsRepository.class);
        ProductSerialNumbers device = new ProductSerialNumbers();
        device.setMerchant(merchants.findById(merchantId).orElseThrow());
        when(serials.findByMidAndTid("MID1", "TID1")).thenReturn(List.of(device));

        ChargebackMoneyService money = new ChargebackMoneyService(repo(em, MerchantWalletRepository.class),
                ledgerOn(em), merchants);
        return new ChargebackService(repo(em, ChargebackCaseRepository.class), repo(em, ChargebackEventRepository.class),
                repo(em, ChargebackAttachmentRepository.class), vendorTxns, serials, merchants,
                mock(UserRepository.class), mock(EmployeeProfileRepository.class), money,
                new ChargebackFileService(files.toString(), 5 * 1024 * 1024, 5), mock(ChargebackNotificationService.class), "");
    }

    private ChargebackQueryService queryOn(EntityManager em) {
        return new ChargebackQueryService(repo(em, ChargebackCaseRepository.class), repo(em, ChargebackEventRepository.class),
                repo(em, ChargebackAttachmentRepository.class), mock(VendorTransactionsRepository.class),
                mock(ProductSerialsRepository.class), merchantsOn(em), repo(em, MerchantWalletRepository.class),
                new ChargebackFileService(files.toString(), 5 * 1024 * 1024, 5), 3);
    }

    private OpenCaseRequest request(String amount) {
        return new OpenCaseRequest(merchantId, REF, new BigDecimal(amount), ChargebackReason.SERVICE_NOT_RECEIVED,
                ChargebackPriority.HIGH, "Some Bank", "BANK-1", LocalDate.now(), null, "internal note");
    }

    private Long open(String amount) {
        return inTx(em -> serviceOn(em).openCase(ADMIN, request(amount), null));
    }

    private MerchantWallet wallet() {
        return inTx(em -> repo(em, MerchantWalletRepository.class).findByMerchantId(merchantId).orElseThrow());
    }

    private long ledgerRows() {
        return inTx(em -> ((Number) em.createNativeQuery(
                "SELECT COUNT(*) FROM merchant_transaction_details WHERE service = 'CHARGEBACK'").getSingleResult()).longValue());
    }

    private ChargebackCase load(Long id) {
        return inTx(em -> em.find(ChargebackCase.class, id));
    }

    // ------------------------------------------------------------------------------------ the flow

    @Test
    void openingACase_savesIt_andHoldsTheMoney_inTheDatabase() {
        Long id = open("250.00");

        ChargebackCase c = load(id);
        assertEquals("CB-" + String.format("%06d", id), c.getCaseNumber());
        assertEquals(ChargebackStatus.UNDER_REVIEW, c.getStatus());
        assertEquals(0, new BigDecimal("250.00").compareTo(c.getLienAmount()));
        assertEquals(REF, c.getActiveTxnKey());

        MerchantWallet w = wallet();
        assertEquals(0, new BigDecimal("250.00").compareTo(DisputeHold.of(w)));
        assertEquals(0, new BigDecimal("1000.00").compareTo(w.getAvailableBalance()), "a lien holds money, it does not move it");
        assertEquals(0, new BigDecimal("750.00").compareTo(DisputeHold.withdrawable(w)));
        assertThrows(IllegalStateException.class, () -> DisputeHold.requireWithdrawable(w, new BigDecimal("800")),
                "the held 250 cannot be spent");
        assertDoesNotThrow(() -> DisputeHold.requireWithdrawable(w, new BigDecimal("750")));
    }

    @Test
    void aLostCase_debitsTheWalletOnce_releasesTheLien_andWritesTheLedgerRow() {
        Long id = open("250.00");

        inTx(em -> {
            serviceOn(em).resolve(ADMIN, id, new ResolveRequest("LOST", "bank rejected"));
            return null;
        });

        MerchantWallet w = wallet();
        assertEquals(0, new BigDecimal("750.00").compareTo(w.getAvailableBalance()));
        assertEquals(0, DisputeHold.of(w).signum());
        assertEquals(1, ledgerRows());
        ChargebackCase c = load(id);
        assertEquals(ChargebackStatus.LOST, c.getStatus());
        assertNull(c.getActiveTxnKey());
        assertNotNull(c.getDebitLedgerId());
    }

    @Test
    void aWonCase_releasesTheLien_andMovesNoMoney() {
        Long id = open("250.00");

        inTx(em -> {
            serviceOn(em).resolve(ADMIN, id, new ResolveRequest("WON", null));
            return null;
        });

        MerchantWallet w = wallet();
        assertEquals(0, new BigDecimal("1000.00").compareTo(w.getAvailableBalance()));
        assertEquals(0, DisputeHold.of(w).signum());
        assertEquals(0, ledgerRows());
    }

    @Test
    void aLostCaseCanLeaveTheWalletNegative_andTheMerchantIsTold() {
        inTx(em -> {
            MerchantWallet w = repo(em, MerchantWalletRepository.class).findByMerchantId(merchantId).orElseThrow();
            w.setAvailableBalance(new BigDecimal("100.00"));
            return null;
        });
        Long id = open("250.00");

        inTx(em -> {
            serviceOn(em).resolve(ADMIN, id, new ResolveRequest("LOST", null));
            return null;
        });

        assertEquals(0, new BigDecimal("-150.00").compareTo(wallet().getAvailableBalance()));
        MerchantCaseDetail detail = inTx(em -> queryOn(em).merchantDetail(merchantId, id));
        assertTrue(detail.events().stream().anyMatch(e -> e.message() != null && e.message().contains("negative")));
    }

    @Test
    void aCancelledCase_releasesTheLien_andFreesTheTransactionForANewCase() {
        Long id = open("250.00");
        inTx(em -> {
            serviceOn(em).cancel(ADMIN, id, new CancelRequest("opened by mistake"));
            return null;
        });

        assertEquals(0, DisputeHold.of(wallet()).signum());
        assertEquals(ChargebackStatus.CLOSED, load(id).getStatus());
        Long again = open("100.00");
        assertNotEquals(id, again);
    }

    // ------------------------------------------------------------------------------------ at the same moment

    private <T> List<Object> runAtTheSameMoment(int threads, Function<EntityManager, T> work) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch go = new CountDownLatch(1);
        List<Future<Object>> futures = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            futures.add(pool.submit(() -> {
                ready.countDown();
                go.await();
                try {
                    return inTx(work);
                } catch (Throwable t) {
                    return t;
                }
            }));
        }
        ready.await();
        go.countDown();
        List<Object> results = new ArrayList<>();
        for (Future<Object> f : futures) {
            results.add(f.get(60, TimeUnit.SECONDS));
        }
        pool.shutdownNow();
        return results;
    }

    @Test
    void twoAdminsDecidingTheSameCaseAtTheSameMoment_moveTheMoneyOnce() throws Exception {
        Long id = open("250.00");

        List<Object> results = runAtTheSameMoment(2, em -> {
            serviceOn(em).resolve(ADMIN, id, new ResolveRequest("LOST", null));
            return "done";
        });

        long ok = results.stream().filter(r -> "done".equals(r)).count();
        long refused = results.stream().filter(r -> r instanceof ChargebackApiException e && e.getStatus() == HttpStatus.CONFLICT).count();
        assertEquals(1, ok, "exactly one decision goes through: " + results);
        assertEquals(1, refused, "the other is told the case is already decided: " + results);
        assertEquals(0, new BigDecimal("750.00").compareTo(wallet().getAvailableBalance()), "debited ONCE, not twice");
        assertEquals(1, ledgerRows());
        assertEquals(0, DisputeHold.of(wallet()).signum());
    }

    @Test
    void aWonAndALostAtTheSameMoment_ends_asExactlyOneOfThem() throws Exception {
        Long id = open("250.00");
        List<String> outcomes = List.of("WON", "LOST");
        ConcurrentLinkedQueue<String> next = new ConcurrentLinkedQueue<>(outcomes);

        List<Object> results = runAtTheSameMoment(2, em -> {
            serviceOn(em).resolve(ADMIN, id, new ResolveRequest(next.poll(), null));
            return "done";
        });

        assertEquals(1, results.stream().filter(r -> "done".equals(r)).count(), results.toString());
        ChargebackStatus status = load(id).getStatus();
        BigDecimal balance = wallet().getAvailableBalance();
        if (status == ChargebackStatus.WON) {
            assertEquals(0, new BigDecimal("1000.00").compareTo(balance));
            assertEquals(0, ledgerRows());
        } else {
            assertEquals(ChargebackStatus.LOST, status);
            assertEquals(0, new BigDecimal("750.00").compareTo(balance));
            assertEquals(1, ledgerRows());
        }
        assertEquals(0, DisputeHold.of(wallet()).signum(), "the lien is gone either way, never released twice");
    }

    @Test
    void twoAdminsOpeningTheSameTransactionAtTheSameMoment_leaveOneCaseAndOneLien() throws Exception {
        List<Object> results = runAtTheSameMoment(2, em -> serviceOn(em).openCase(ADMIN, request("250.00"), null));

        long opened = results.stream().filter(r -> r instanceof Long).count();
        long refused = results.stream().filter(r -> r instanceof ChargebackApiException e && e.getStatus() == HttpStatus.CONFLICT).count();
        assertEquals(1, opened, results.toString());
        assertEquals(1, refused, results.toString());
        assertEquals(0, new BigDecimal("250.00").compareTo(DisputeHold.of(wallet())), "the lien is held once, not twice");
        long rows = inTx(em -> ((Number) em.createNativeQuery("SELECT COUNT(*) FROM chargeback_case").getSingleResult()).longValue());
        assertEquals(1, rows);
    }

    // ------------------------------------------------------------------------------------ the two sides of the conversation

    @Test
    void theMerchantSeesTheirOwnCase_withoutTheInternalParts() {
        Long id = inTx(em -> serviceOn(em).openCase(ADMIN, request("250.00"),
                List.of(new MockMultipartFile("files", "notice.pdf", "application/pdf", "%PDF-1.4 x".getBytes()))));
        inTx(em -> {
            serviceOn(em).addNote(ADMIN, id, new MessageRequest("internal: call the bank", false), null);
            serviceOn(em).requestDetails(ADMIN, id, new MessageRequest("Please send the delivery proof", null), null);
            return null;
        });
        inTx(em -> {
            serviceOn(em).merchantReply(merchantId, id, new MessageRequest("Here it is",
                    null), List.of(new MockMultipartFile("files", "proof.pdf", "application/pdf", "%PDF-1.4 y".getBytes())));
            return null;
        });

        MerchantCaseDetail merchant = inTx(em -> queryOn(em).merchantDetail(merchantId, id));
        CaseDetail admin = inTx(em -> queryOn(em).detail(id, true));

        assertTrue(admin.events().size() > merchant.events().size(), "the admin sees more than the merchant");
        assertTrue(merchant.events().stream().allMatch(EventView::visibleToMerchant));
        assertTrue(merchant.events().stream().noneMatch(e -> e.message() != null && e.message().contains("internal")));
        assertEquals(1, merchant.attachments().size(), "only their own proof; the bank's notice stays internal");
        assertEquals("proof.pdf", merchant.attachments().get(0).fileName());
        assertEquals(2, admin.attachments().size());
        assertEquals("UNDER_REVIEW", merchant.summary().status(), "after the merchant replied the case is with the admin again");
        assertTrue(admin.summary().needsAdminAttention());
        assertTrue(merchant.canReply());
    }

    @Test
    void anotherMerchant_cannotSeeOrReplyToTheCase() {
        Long id = open("250.00");
        assertEquals(HttpStatus.NOT_FOUND, assertThrows(ChargebackApiException.class,
                () -> inTx(em -> queryOn(em).merchantDetail(merchantId + 999, id))).getStatus());
        assertEquals(HttpStatus.NOT_FOUND, assertThrows(ChargebackApiException.class,
                () -> inTx(em -> {
                    serviceOn(em).merchantReply(merchantId + 999, id, new MessageRequest("hi", null), null);
                    return null;
                })).getStatus());
    }

    @Test
    void theListsAndTheCardsCountTheRightCases() {
        Long id = open("250.00");
        inTx(em -> {
            serviceOn(em).requestDetails(ADMIN, id, new MessageRequest("need proof", null), null);
            return null;
        });

        DashboardSummary s = inTx(em -> queryOn(em).summary());
        PageResult<CaseRow> evidence = inTx(em -> queryOn(em).list("evidence", null, null, null, null, null, 0, 20));
        PageResult<CaseRow> resolved = inTx(em -> queryOn(em).list("resolved", null, null, null, null, null, 0, 20));
        PageResult<CaseRow> found = inTx(em -> queryOn(em).list("all", "BANK-1", null, null, null, null, 0, 20));
        MerchantSummary mine = inTx(em -> queryOn(em).merchantSummary(merchantId));

        assertEquals(1, s.openCases());
        assertEquals(1, s.evidenceQueue());
        assertEquals(0, s.underReview());
        assertEquals(0, new BigDecimal("250.00").compareTo(s.disputedVolume()));
        assertEquals(1, evidence.total());
        assertEquals(0, resolved.total());
        assertEquals(1, found.total(), "search by the bank's reference");
        assertEquals("Shop One", found.items().get(0).merchantName());
        assertEquals(1, mine.needsYourReply());
        assertEquals(1, mine.unseenUpdates(), "the merchant has not opened the update yet");
        assertEquals(0, new BigDecimal("250.00").compareTo(mine.amountHeld()));

        inTx(em -> {
            serviceOn(em).merchantSeen(merchantId, id);
            return null;
        });
        assertEquals(0, inTx(em -> queryOn(em).merchantSummary(merchantId)).unseenUpdates());
    }
}
