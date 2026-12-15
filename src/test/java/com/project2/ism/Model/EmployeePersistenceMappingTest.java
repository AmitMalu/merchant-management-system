package com.project2.ism.Model.Employee;

import com.project2.ism.Repository.DepartmentMasterRepository;
import com.project2.ism.Repository.EmployeeProfileRepository;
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
 * Checks, without a database, that the new Employee Management entities map, that every query written for them
 * is valid, and writes the table definitions Hibernate would create to target/employee_schema.sql.
 */
class EmployeePersistenceMappingTest {

    private static StandardServiceRegistry registry;
    private static Metadata metadata;
    private static SessionFactory sessionFactory;

    private static final File SCHEMA_FILE = new File("target/employee_schema.sql");

    @BeforeAll
    static void boot() {
        SCHEMA_FILE.getParentFile().mkdirs();
        SCHEMA_FILE.delete();
        registry = new StandardServiceRegistryBuilder()
                .applySetting("hibernate.dialect", "org.hibernate.dialect.MySQLDialect")
                .applySetting("hibernate.boot.allow_jdbc_metadata_access", "false")
                .applySetting("hibernate.hbm2ddl.auto", "none")
                // write the CREATE TABLE script to a file instead of running it
                .applySetting("jakarta.persistence.schema-generation.database.action", "none")
                .applySetting("jakarta.persistence.schema-generation.scripts.action", "create")
                .applySetting("jakarta.persistence.schema-generation.scripts.create-target", SCHEMA_FILE.getPath())
                .build();
        metadata = new MetadataSources(registry)
                .addAnnotatedClass(DepartmentMaster.class)
                .addAnnotatedClass(ShiftMaster.class)
                .addAnnotatedClass(EmployeeProfile.class)
                .addAnnotatedClass(EmployeeShiftOverride.class)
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
                DepartmentMasterRepository.class.getMethod("findActiveByScope", DepartmentScopeType.class),
                EmployeeProfileRepository.class.getMethod("countByDepartment"),
                EmployeeProfileRepository.class.getMethod("highestEmployeeNumber"));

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
                {"profile", "findByUserId"},
                {"profile", "findByEmployeeCode"},
                {"profile", "existsByUserId"},
                {"profile", "findByDepartment_Id"},
                {"profile", "countByStatus"},
                {"department", "findByCode"},
                {"department", "existsByCode"},
                {"department", "findAllByOrderByNameAsc"},
                {"shift", "findByCode"},
                {"shift", "existsByCode"},
                {"shift", "findAllByOrderByNameAsc"},
                {"shift", "findByActiveTrueOrderByNameAsc"},
                {"override", "findByEmployeeIdAndOverrideDate"},
                {"override", "findTop20ByEmployeeIdOrderByOverrideDateDescIdDesc"},
        };
        for (String[] d : derived) {
            Class<?> domain = switch (d[0]) {
                case "profile" -> EmployeeProfile.class;
                case "department" -> DepartmentMaster.class;
                case "shift" -> ShiftMaster.class;
                case "override" -> EmployeeShiftOverride.class;
                default -> EmployeeShiftOverride.class;
            };
            assertDoesNotThrow(() -> new PartTree(d[1], domain), d[0] + "." + d[1]);
        }
    }

    @Test
    void theTableDefinitionsAreWrittenForReview() throws Exception {
        assertTrue(SCHEMA_FILE.exists(), "Hibernate should have written " + SCHEMA_FILE);
        String ddl = Files.readString(SCHEMA_FILE.toPath()).toLowerCase();
        assertTrue(ddl.contains("create table employee_profile"), ddl);
        assertTrue(ddl.contains("create table department_master"));
        assertTrue(ddl.contains("create table department_scope"));
        assertTrue(ddl.contains("create table shift_master"));
        assertTrue(ddl.contains("create table employee_shift_override"));
        assertTrue(ddl.contains("employee_code"), "the employee code column must exist");
    }
}
