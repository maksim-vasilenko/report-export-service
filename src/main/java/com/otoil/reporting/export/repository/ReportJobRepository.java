package com.otoil.reporting.export.repository;

import com.otoil.reporting.export.domain.ReportJob;
import com.otoil.reporting.export.domain.ReportType;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;

public interface ReportJobRepository extends JpaRepository<ReportJob, UUID> {

    Optional<ReportJob> findByReportTypeAndPeriodStartAndPeriodEnd(
            ReportType reportType, LocalDate periodStart, LocalDate periodEnd);
}