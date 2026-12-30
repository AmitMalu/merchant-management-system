package com.project2.ism.Repository;

import com.project2.ism.Model.Invoice.InvoiceSettings;
import org.springframework.data.jpa.repository.JpaRepository;

public interface InvoiceSettingsRepository extends JpaRepository<InvoiceSettings, Long> {
}
