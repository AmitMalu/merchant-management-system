package com.project2.ism.Service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.project2.ism.DTO.PayoutDTO.PayoutLogDto;
import com.project2.ism.Model.Payment.PaymentVendorResponseLog;
import com.project2.ism.Repository.PaymentVendorResponseLogRepository;
import jakarta.persistence.EntityManager;
import org.hibernate.SessionFactory;
import org.hibernate.boot.MetadataSources;
import org.hibernate.boot.registry.StandardServiceRegistry;
import org.hibernate.boot.registry.StandardServiceRegistryBuilder;
import org.junit.jupiter.api.*;
import org.springframework.data.jpa.repository.support.JpaRepositoryFactory;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The payout log search against a real (in-memory H2) database. Skipped when H2 is not on the test classpath:
 * ./mvnw test -Dtest=PayoutLogDatabaseTest -Dmaven.test.additionalClasspath=<path to h2-2.3.232.jar>
 */
class PayoutLogDatabaseTest {

    private static final String VIMO_PAYOUT = "/payoutapi/api/Payment/payout";

    private static StandardServiceRegistry registry;
    private static SessionFactory sessionFactory;
    private EntityManager em;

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
                .applySetting("jakarta.persistence.jdbc.url", "jdbc:h2:mem:payoutlog;MODE=MySQL;DB_CLOSE_DELAY=-1")
                .applySetting("jakarta.persistence.jdbc.user", "sa")
                .applySetting("jakarta.persistence.jdbc.password", "")
                .applySetting("hibernate.hbm2ddl.auto", "create-drop")
                .build();
        sessionFactory = new MetadataSources(registry).addAnnotatedClass(PaymentVendorResponseLog.class)
                .buildMetadata().buildSessionFactory();
    }

    @AfterAll
    static void shutDown() {
        if (sessionFactory != null) sessionFactory.close();
        if (registry != null) StandardServiceRegistryBuilder.destroy(registry);
    }

    @BeforeEach
    void seed() {
        em = sessionFactory.createEntityManager();
        em.getTransaction().begin();
        em.createQuery("delete from PaymentVendorResponseLog").executeUpdate();
        row(VIMO_PAYOUT, 1, 200, "{\"merchantRefId\":\"MER1\",\"amount\":100}",
                "{\"txnStatus\":\"SUCCESS\",\"txnStatusCode\":\"000\",\"responseMessage\":\"Done\"}");
        row("nixasoft-payout", 2, 200, "{\"requestId\":\"MER2\"}",
                "{\"statuscode\":\"ERR\",\"status\":\"FAILED\",\"message\":\"Low balance\"}");
        row("nixasoft-balance", 3, 0, "N/A", "N/A");
        row("CALLBACK_ENCRYPTED", 4, 200, "{\"data\":\"sealed\"}", "{\"merchantRefId\":\"MER1\"}");
        row("BILL_PAYMENT", 5, 200, "{\"merchantRefId\":\"MER1\"}", "{}");           // a bill payment, not a payout
        row("/bbpsapi/api/billercategories/x", 6, 200, "{}", "{}");                  // a biller list
        em.getTransaction().commit();
    }

    @AfterEach
    void close() {
        em.close();
    }

    @Test
    void onlyPayoutCallsOfBothVendors_newestFirst() {
        List<PayoutLogDto> all = search(null, null, false, null);
        assertEquals(List.of("Callback", "Balance check", "Transfer", "Transfer"),
                all.stream().map(PayoutLogDto::action).toList());
        assertEquals(List.of("ViMoPay", "Nixasoft", "Nixasoft", "ViMoPay"),
                all.stream().map(PayoutLogDto::vendor).toList());
        assertEquals("FAILED | Low balance | code ERR", all.get(2).result());
        assertEquals("SUCCESS | Done | code 000", all.get(3).result());
        assertNull(all.get(1).response(), "N/A is shown as nothing");
    }

    @Test
    void filtersByVendorTypeErrorsReferenceAndDate() {
        assertEquals(2, search("NIXASOFT", null, false, null).size());
        assertEquals(2, search("VIMOPAY", null, false, null).size());
        assertEquals(2, search("all", "TRANSFER", false, null).size());
        assertEquals("Balance check", search(null, null, true, null).get(0).action());
        assertEquals(1, search(null, null, true, null).size());
        assertEquals(List.of("Callback", "Transfer"),
                search(null, null, false, "MER1").stream().map(PayoutLogDto::action).toList(),
                "the bill payment with the same reference is left out");
        assertTrue(search(null, null, false, "MER%").isEmpty(), "% is searched as text, not as a wildcard");

        PayoutLogService service = service();
        LocalDate day = LocalDate.of(2026, 12, 30);
        assertEquals(4, service.search(null, null, false, null, day, day, 0, 100).getTotalElements());
        assertEquals(0, service.search(null, null, false, null, day.plusDays(1), null, 0, 100).getTotalElements());
    }

    private List<PayoutLogDto> search(String vendor, String type, boolean errors, String reference) {
        return service().search(vendor, type, errors, reference, null, null, 0, 100).getContent();
    }

    private PayoutLogService service() {
        return new PayoutLogService(new JpaRepositoryFactory(em).getRepository(PaymentVendorResponseLogRepository.class),
                new ObjectMapper(), VIMO_PAYOUT);
    }

    private void row(String api, int minute, int status, String request, String decrypted) {
        PaymentVendorResponseLog log = new PaymentVendorResponseLog();
        log.setVendorId(1L);
        log.setApiName(api);
        log.setStatusCode(status);
        log.setRequestPayload(request);
        log.setEncryptedRequest("N/A");
        log.setEncryptedResponse("N/A");
        log.setDecryptedResponse(decrypted);
        log.setCreatedOn(LocalDateTime.of(2026, 12, 30, 10, minute));
        em.persist(log);
    }
}
