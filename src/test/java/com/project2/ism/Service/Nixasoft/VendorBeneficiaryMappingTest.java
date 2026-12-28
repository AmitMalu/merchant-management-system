package com.project2.ism.Service.Nixasoft;

import com.project2.ism.Model.Payout.PayoutBanks;
import com.project2.ism.Model.Payout.PayoutTransaction;
import com.project2.ism.Model.Payout.VendorBeneficiary;
import com.project2.ism.Repository.VendorBeneficiaryRepository;
import org.hibernate.Session;
import org.hibernate.SessionFactory;
import org.hibernate.boot.MetadataSources;
import org.hibernate.boot.registry.StandardServiceRegistry;
import org.hibernate.boot.registry.StandardServiceRegistryBuilder;
import org.junit.jupiter.api.Test;
import org.springframework.data.repository.query.parser.PartTree;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;

/**
 * A mistake in a query or a repository method name stops the application from starting. This checks them without a
 * database.
 */
class VendorBeneficiaryMappingTest {

    @Test
    void theQueryAndTheMethodNamesFitTheEntities() {
        StandardServiceRegistry registry = new StandardServiceRegistryBuilder()
                .applySetting("hibernate.dialect", "org.hibernate.dialect.MySQLDialect")
                .applySetting("hibernate.boot.allow_jdbc_metadata_access", false)
                .build();
        try (SessionFactory factory = new MetadataSources(registry)
                .addAnnotatedClass(PayoutBanks.class)
                .addAnnotatedClass(VendorBeneficiary.class)
                .buildMetadata()
                .buildSessionFactory();
             Session session = factory.openSession()) {

            assertDoesNotThrow(() ->
                    session.createQuery(VendorBeneficiaryRepository.BANKS_NOT_REGISTERED, PayoutBanks.class));
            assertDoesNotThrow(() ->
                    session.createQuery(VendorBeneficiaryRepository.FOR_ACCOUNT, VendorBeneficiary.class));
            assertDoesNotThrow(() ->
                    session.createQuery(VendorBeneficiaryRepository.COUNT_BY_STATUS, Object[].class));
            assertDoesNotThrow(() ->
                    session.createQuery(VendorBeneficiaryRepository.COUNT_BANKS_WITHOUT_CONTACT, Long.class));
            assertDoesNotThrow(() -> session.createMutationQuery(VendorBeneficiaryRepository.CHECK_NOW));
            assertDoesNotThrow(() -> session.createMutationQuery(VendorBeneficiaryRepository.TRY_AGAIN));
        }
        assertDoesNotThrow(() -> new PartTree("findByPayoutBankId", VendorBeneficiary.class));
        assertDoesNotThrow(() -> new PartTree("findByVendorIdAndStatusIn", VendorBeneficiary.class));
        assertDoesNotThrow(() -> new PartTree(
                "findTop20ByVendorIdAndStatusInAndNextCheckAtLessThanEqualOrderByNextCheckAtAsc",
                VendorBeneficiary.class));
        assertDoesNotThrow(() -> new PartTree("findByVendorIdAndStatus", PayoutTransaction.class));
        assertDoesNotThrow(() -> new PartTree("findByVendorIdAndStatusAndCreatedAtBeforeOrderByCreatedAtDesc",
                PayoutTransaction.class));
    }
}
