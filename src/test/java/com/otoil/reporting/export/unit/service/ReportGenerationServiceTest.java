package com.otoil.reporting.export.unit.service;

import com.otoil.reporting.export.domain.ProductionRecord;
import com.otoil.reporting.export.domain.ReportJob;
import com.otoil.reporting.export.domain.ReportJobStatus;
import com.otoil.reporting.export.domain.ReportType;
import com.otoil.reporting.export.repository.ProductionRecordRepository;
import com.otoil.reporting.export.repository.ReportJobRepository;
import com.otoil.reporting.export.service.ReportGenerationService;
import com.otoil.reporting.export.service.portal.RegulatoryPortalClient;
import com.otoil.reporting.export.service.portal.RegulatoryPortalException;
import com.otoil.reporting.export.service.portal.AcceptedStatus;
import com.otoil.reporting.export.service.portal.RegulatoryPortalSubmissionResult;
import com.otoil.reporting.export.service.s3.S3UploadService;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;


@ExtendWith(MockitoExtension.class)
class ReportGenerationServiceTest {

    @Mock
    private ProductionRecordRepository productionRecordRepository;
    @Mock
    private ReportJobRepository reportJobRepository;
    @Mock
    private S3UploadService s3UploadService;
    @Mock
    private RegulatoryPortalClient regulatoryPortalClient;

    private ReportGenerationService service;

    @BeforeEach
    void setUp() {
        service = new ReportGenerationService(
                productionRecordRepository, reportJobRepository, s3UploadService, regulatoryPortalClient,
                new SimpleMeterRegistry(), 5, 500);
    }

    @Test
    void generateAndSubmitDailyReport_alreadySubmitted_skipsRegeneration() {
        LocalDate date = LocalDate.of(2026, 6, 1);
        ReportJob existing = jobWithStatus(ReportJobStatus.SUBMITTED, date);
        when(reportJobRepository.findByReportTypeAndPeriodStartAndPeriodEnd(
                ReportType.DAILY_PRODUCTION, date, date)).thenReturn(Optional.of(existing));

        ReportJob result = service.generateAndSubmitDailyReport(date);

        assertThat(result.getStatus()).isEqualTo(ReportJobStatus.SUBMITTED);
        verifyNoInteractions(productionRecordRepository, s3UploadService, regulatoryPortalClient);
    }

    @Test
    void generateAndSubmitDailyReport_happyPath_endsUpSubmitted() {
        LocalDate date = LocalDate.of(2026, 6, 2);
        ReportJob newJob = jobWithStatus(ReportJobStatus.PENDING, date);

        when(reportJobRepository.findByReportTypeAndPeriodStartAndPeriodEnd(
                ReportType.DAILY_PRODUCTION, date, date)).thenReturn(Optional.of(newJob));

        List<ReportJobStatus> savedStatuses = new ArrayList<>();
        when(reportJobRepository.save(any(ReportJob.class))).thenAnswer(invocation -> {
            ReportJob job = invocation.getArgument(0);
            savedStatuses.add(job.getStatus());
            return job;
        });

        Page<ProductionRecord> page = new PageImpl<>(List.of(sampleRecord(date)));
        when(productionRecordRepository.findByMeasurementDateBetween(eq(date), eq(date), any(Pageable.class)))
                .thenReturn(page);

        when(s3UploadService.upload(any(), any())).thenReturn("reports/daily_production/2026-06-02.xlsx");
        when(regulatoryPortalClient.submit(any(ReportJob.class)))
                .thenReturn(new RegulatoryPortalSubmissionResult("ext-1", AcceptedStatus.ACCEPTED));

        ReportJob result = service.generateAndSubmitDailyReport(date);

        assertThat(result.getStatus()).isEqualTo(ReportJobStatus.SUBMITTED);
        assertThat(result.getExternalSubmissionId()).isEqualTo("ext-1");
        assertThat(result.getS3ObjectKey()).isEqualTo("reports/daily_production/2026-06-02.xlsx");

        assertThat(savedStatuses)
                .contains(ReportJobStatus.IN_PROGRESS, ReportJobStatus.COMPLETED, ReportJobStatus.SUBMITTED);
    }

    @Test
    void generateAndSubmitDailyReport_portalFails_jobEndsUpFailedButNotCrash() {
        LocalDate date = LocalDate.of(2026, 6, 3);
        ReportJob newJob = jobWithStatus(ReportJobStatus.PENDING, date);

        when(reportJobRepository.findByReportTypeAndPeriodStartAndPeriodEnd(
                ReportType.DAILY_PRODUCTION, date, date)).thenReturn(Optional.of(newJob));
        when(reportJobRepository.save(any(ReportJob.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        when(productionRecordRepository.findByMeasurementDateBetween(eq(date), eq(date), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(sampleRecord(date))));
        when(s3UploadService.upload(any(), any())).thenReturn("reports/daily_production/2026-06-03.xlsx");
        when(regulatoryPortalClient.submit(any(ReportJob.class)))
                .thenThrow(new RegulatoryPortalException("portal unavailable"));

        ReportJob result = service.generateAndSubmitDailyReport(date);

        assertThat(result.getStatus()).isEqualTo(ReportJobStatus.FAILED);
        assertThat(result.getErrorMessage()).contains("portal unavailable");
    }

    private ReportJob jobWithStatus(ReportJobStatus status, LocalDate date) {
        ReportJob job = new ReportJob();
        job.setId(UUID.randomUUID());
        job.setReportType(ReportType.DAILY_PRODUCTION);
        job.setPeriodStart(date);
        job.setPeriodEnd(date);
        job.setStatus(status);
        job.setAttemptCount(0);
        return job;
    }

    private ProductionRecord sampleRecord(LocalDate date) {
        return ProductionRecord.builder()
                .wellCode("W-1")
                .fieldName("Test")
                .measurementDate(date)
                .oilVolumeTons(new BigDecimal("10.000"))
                .waterCutPercent(new BigDecimal("5.00"))
                .build();
    }
}
