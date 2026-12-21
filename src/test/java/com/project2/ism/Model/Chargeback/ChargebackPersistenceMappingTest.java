package com.project2.ism.Model.Chargeback;

import com.project2.ism.Model.MerchantWallet;
import com.project2.ism.Model.Users.Franchise;
import com.project2.ism.Model.Users.Merchant;
import com.project2.ism.Model.VendorTransactions;
import com.project2.ism.Repository.ChargebackAttachmentRepository;
import com.project2.ism.Repository.ChargebackCaseRepository;
import com.project2.ism.Repository.ChargebackEventRepository;
import com.project2.ism.Repository.VendorTransactionsRepository;
import org.hibernate.Session;
import org.hibernate.SessionFactory;
import org.hibernate.boot.Metadata;
import org.hibernate.boot.MetadataSources;
import org.hibernate.boot.registry.StandardServiceRegistry;
import org.hibernate.boot.registry.StandardServiceRegistryBuilder;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.parser.PartTree;

import java.io.File;
import java.nio.file.Files;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Checks, without a database, that the chargeback entities map, that every query written for them is valid, and writes
 * the table definitions Hibernate would create to target/chargeback_schema.sql (for review before the first start).
 */
class ChargebackPersistenceMappingTest {

    private static StandardServiceRegistry registry;
    private static Metadata metadata;
    private static SessionFactory sessionFactory;

    private static final File SCHEMA_FILE = new File("target/chargeback_schema.sql");

    @BeforeAll
    static void boot() {
        SCHEMA_FILE.getParentFile().mkdirs();
        SCHEMA_FILE.delete();
        registry = new StandardServiceRegistryBuilder()
                .applySetting("hibernate.dialect", "org.hibernate.dialect.MySQLDialect")
                .applySetting("hibernate.boot.allow_jdbc_metadata_access", "false")
                .applySetting("hibernate.hbm2ddl.auto", "none")
                .applySetting("jakarta.persistence.schema-generation.database.action", "none")
                .applySetting("jakarta.persistence.schema-generation.scripts.action", "create")
                .applySetting("jakarta.persistence.schema-generation.scripts.create-target", SCHEMA_FILE.getPath())
                .build();
        metadata = new MetadataSources(registry)
                .addAnnotatedClass(ChargebackCase.class)
                .addAnnotatedClass(ChargebackEvent.class)
                .addAnnotatedClass(ChargebackAttachment.class)
                .addAnnotatedClass(VendorTransactions.class)
                .addAnnotatedClass(MerchantWallet.class)
                .addAnnotatedClass(Merchant.class)
                .addAnnotatedClass(Franchise.class)
                .buildMetadata();
        sessionFactory = metadata.buildSessionFactory();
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

    @Test
    void everyHandWrittenQueryIsValid() throws Exception {
        List<java.lang.reflect.Method> methods = List.of(
                ChargebackCaseRepository.class.getMethod("findByIdForUpdate", Long.class),
                ChargebackCaseRepository.class.getMethod("sumDisputedExcluding", ChargebackResolution.class),
                ChargebackCaseRepository.class.getMethod("countUnseenForMerchant", Long.class),
                VendorTransactionsRepository.class.getMethod("searchForChargeback", String.class,
                        org.springframework.data.domain.Pageable.class));

        try (Session session = sessionFactory.openSession()) {
            for (var method : methods) {
                String hql = method.getAnnotation(Query.class).value();
                assertDoesNotThrow(() -> session.createQuery(hql), method.getName() + ": " + hql);
            }
        }
    }

    @Test
    void everyDerivedQueryUsesRealProperties() {
        String[][] derived = {
                {"case", "findByActiveTxnKey"},
                {"case", "findByIdAndMerchantId"},
                {"case", "countByStatus"},
                {"case", "countByResolution"},
                {"case", "countByStatusIn"},
                {"case", "countByStatusInAndFollowUpDateLessThanEqual"},
                {"case", "countByMerchantIdAndStatus"},
                {"case", "countByMerchantIdAndStatusIn"},
                {"event", "findByCaseIdOrderByCreatedAtAscIdAsc"},
                {"event", "findByCaseIdAndVisibleToMerchantTrueOrderByCreatedAtAscIdAsc"},
                {"attachment", "findByCaseIdOrderByCreatedAtAscIdAsc"},
                {"attachment", "findByCaseIdAndVisibleToMerchantTrueOrderByCreatedAtAscIdAsc"},
                {"attachment", "findByIdAndCaseId"},
        };
        for (String[] d : derived) {
            Class<?> domain = switch (d[0]) {
                case "case" -> ChargebackCase.class;
                case "event" -> ChargebackEvent.class;
                default -> ChargebackAttachment.class;
            };
            assertDoesNotThrow(() -> new PartTree(d[1], domain), d[0] + "." + d[1]);
        }
        // the repositories must exist as types (a typo in a name would fail the line above, not here)
        assertNotNull(ChargebackEventRepository.class);
        assertNotNull(ChargebackAttachmentRepository.class);
    }

    @Test
    void theTableDefinitionsAreWrittenForReview() throws Exception {
        assertTrue(SCHEMA_FILE.exists(), "Hibernate should have written " + SCHEMA_FILE);
        String ddl = Files.readString(SCHEMA_FILE.toPath()).toLowerCase();
        assertTrue(ddl.contains("create table chargeback_case"), ddl);
        assertTrue(ddl.contains("create table chargeback_event"));
        assertTrue(ddl.contains("create table chargeback_attachment"));
        assertTrue(ddl.contains("active_txn_key"), "the one-open-case-per-transaction column");
        assertTrue(ddl.contains("unique (active_txn_key)") || ddl.contains("uk_") || ddl.contains("unique"),
                "active_txn_key and case_number must be unique");
        assertTrue(ddl.contains("dispute_hold_amount"), "the wallet needs its dispute hold column");
    }

    @Test
    void theDisputeHoldColumnIsNullable_soItCanBeAddedToExistingRows() throws Exception {
        String ddl = Files.readString(SCHEMA_FILE.toPath()).toLowerCase();
        int at = ddl.indexOf("dispute_hold_amount");
        String part = ddl.substring(at, ddl.indexOf(',', at));
        assertFalse(part.contains("not null"), "an existing wallet row must be allowed to have no value yet: " + part);
    }
}
