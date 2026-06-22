package com.otoil.reporting.export.repository;

import com.otoil.reporting.export.domain.ProductionRecord;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;

public interface ProductionRecordRepository extends JpaRepository<ProductionRecord, Long> {

    Page<ProductionRecord> findByMeasurementDateBetween(LocalDate from, LocalDate to, Pageable pageable);
}