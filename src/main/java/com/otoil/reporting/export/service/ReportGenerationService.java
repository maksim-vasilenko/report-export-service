package com.otoil.reporting.export.service;

import com.otoil.reporting.export.domain.ProductionRecord;
import com.otoil.reporting.export.domain.ReportJob;
import com.otoil.reporting.export.domain.ReportJobStatus;
import com.otoil.reporting.export.domain.ReportType;
import com.otoil.reporting.export.repository.ProductionRecordRepository;
import com.otoil.reporting.export.repository.ReportJobRepository;
import com.otoil.reporting.export.service.excel.ExcelReportWriter;
import com.otoil.reporting.export.service.portal.RegulatoryPortalClient;
import com.otoil.reporting.export.service.portal.RegulatoryPortalException;
import com.otoil.reporting.export.service.portal.RegulatoryPortalSubmissionResult;
import com.otoil.reporting.export.service.s3.S3UploadService;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

@Slf4j
@Service
public class ReportGenerationService {

    private static final DateTimeFormatter KEY_DATE_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd");
    private static final String MDC_REPORT_DATE = "reportDate";
    private static final String MDC_JOB_ID = "jobId";
    private static final String METRIC_JOBS_COMPLETED = "report.jobs.completed";
    private static final String METRIC_JOBS_DURATION = "report.jobs.duration";
    private static final String S3_KEY_PATTERN = "reports/%s/%s.xlsx";

    private final ProductionRecordRepository productionRecordRepository;
    private final ReportJobRepository reportJobRepository;
    private final S3UploadService s3UploadService;
    private final RegulatoryPortalClient regulatoryPortalClient;
    private final MeterRegistry meterRegistry;
    private final int maxAttempts;
    private final int pageSize;

    public ReportGenerationService(
            ProductionRecordRepository productionRecordRepository,
            ReportJobRepository reportJobRepository,
            S3UploadService s3UploadService,
            RegulatoryPortalClient regulatoryPortalClient,
            MeterRegistry meterRegistry,
            @Value("${app.report.max-attempts}") int maxAttempts,
            @Value("${app.report.page-size}") int pageSize) {
        this.productionRecordRepository = productionRecordRepository;
        this.reportJobRepository = reportJobRepository;
        this.s3UploadService = s3UploadService;
        this.regulatoryPortalClient = regulatoryPortalClient;
        this.meterRegistry = meterRegistry;
        this.maxAttempts = maxAttempts;
        this.pageSize = pageSize;
    }

    public Optional<ReportJob> findJob(UUID jobId) {
        return reportJobRepository.findById(jobId);
    }

    public ReportJob getOrCreateDailyJob(LocalDate date) {
        return findOrCreateJob(ReportType.DAILY_PRODUCTION, date, date);
    }

    @Async("reportExecutor")
    public void generateAndSubmitAsync(LocalDate date) {
        generateAndSubmitDailyReport(date);
    }

    public ReportJob generateAndSubmitDailyReport(LocalDate date) {
        MDC.put(MDC_REPORT_DATE, date.toString());
        long startedAt = System.currentTimeMillis();
        ReportJob job = null;
        try {
            job = findOrCreateJob(ReportType.DAILY_PRODUCTION, date, date);
            MDC.put(MDC_JOB_ID, job.getId().toString());

            if (job.getStatus() == ReportJobStatus.SUBMITTED || job.getStatus() == ReportJobStatus.COMPLETED) {
                log.info("Report for {} already processed (status={}), skipping regeneration",
                        date, job.getStatus());
                return job;
            }

            job = process(job);
            return job;
        } finally {
            if (job != null) {
                meterRegistry.counter(METRIC_JOBS_COMPLETED, "status", job.getStatus().name()).increment();
            }
            meterRegistry.timer(METRIC_JOBS_DURATION)
                    .record(System.currentTimeMillis() - startedAt, TimeUnit.MILLISECONDS);
            MDC.remove(MDC_REPORT_DATE);
            MDC.remove(MDC_JOB_ID);
        }
    }

    private ReportJob findOrCreateJob(ReportType type, LocalDate from, LocalDate to) {
        return reportJobRepository.findByReportTypeAndPeriodStartAndPeriodEnd(type, from, to)
                .orElseGet(() -> createJobSafely(type, from, to));
    }

    private ReportJob createJobSafely(ReportType type, LocalDate from, LocalDate to) {
        ReportJob job = new ReportJob();
        job.setReportType(type);
        job.setPeriodStart(from);
        job.setPeriodEnd(to);
        job.setStatus(ReportJobStatus.PENDING);
        job.setAttemptCount(0);
        try {
            ReportJob saved = reportJobRepository.save(job);
            log.info("Created new report job: type={}, period={}..{}", type, from, to);
            return saved;
        } catch (DataIntegrityViolationException e) {
            log.info("Job for period {}..{} already created concurrently, using existing one", from, to);
            return reportJobRepository.findByReportTypeAndPeriodStartAndPeriodEnd(type, from, to)
                    .orElseThrow(() -> e);
        }
    }

    private ReportJob process(ReportJob job) {
        if (job.getAttemptCount() >= maxAttempts) {
            log.error("Job {} has exhausted maximum attempts ({}), manual intervention required",
                    job.getId(), maxAttempts);
            job.setStatus(ReportJobStatus.FAILED);
            job.setErrorMessage("Exhausted maximum attempts (" + maxAttempts + ")");
            return reportJobRepository.save(job);
        }

        job.setStatus(ReportJobStatus.IN_PROGRESS);
        job.setAttemptCount(job.getAttemptCount() + 1);
        job = reportJobRepository.save(job);
        log.info("Started processing report, attempt #{}", job.getAttemptCount());

        if (job.getS3ObjectKey() == null) {
            Path reportFile;
            try {
                reportFile = buildReportFile(job);
            } catch (IOException e) {
                return markFailed(job, "Error building report file", e);
            }

            try {
                String objectKey = uploadToS3(job, reportFile);
                job.setS3ObjectKey(objectKey);
                job.setStatus(ReportJobStatus.COMPLETED);
                job = reportJobRepository.save(job);
            } catch (RuntimeException e) {
                return markFailed(job, "Error uploading report to S3", e);
            } finally {
                cleanupTempFile(reportFile);
            }
        } else {
            log.info("File already uploaded to S3 (key={}), skipping Excel generation", job.getS3ObjectKey());
        }

        try {
            RegulatoryPortalSubmissionResult result = regulatoryPortalClient.submit(job);
            job.setExternalSubmissionId(result != null ? result.submissionId() : null);
            job.setStatus(ReportJobStatus.SUBMITTED);
            job.setErrorMessage(null);
            reportJobRepository.save(job);
            log.info("Report successfully submitted to the regulatory portal, submissionId={}",
                    job.getExternalSubmissionId());
        } catch (RegulatoryPortalException e) {
            return markFailed(job, "Regulatory portal rejected the report", e);
        }

        return job;
    }

    private Path buildReportFile(ReportJob job) throws IOException {
        Path tempFile = Files.createTempFile("daily-production-" + job.getPeriodStart(), ".xlsx");

        try (ExcelReportWriter writer = new ExcelReportWriter()) {
            int pageNumber = 0;
            Page<ProductionRecord> page;

            do {
                page = productionRecordRepository.findByMeasurementDateBetween(
                        job.getPeriodStart(), job.getPeriodEnd(), PageRequest.of(pageNumber, pageSize));

                writer.appendBatch(page.getContent());
                log.debug("Processed page {} ({} rows)", pageNumber, page.getContent().size());

                pageNumber++;
            } while (page.hasNext());
            log.info("Report built: {} data rows", writer.dataRowCount());
            writer.writeTo(tempFile);
        }

        return tempFile;
    }

    private String uploadToS3(ReportJob job, Path reportFile) {
        String objectKey = S3_KEY_PATTERN.formatted(
                job.getReportType().name().toLowerCase(),
                job.getPeriodStart().format(KEY_DATE_FORMAT));
        return s3UploadService.upload(reportFile, objectKey);
    }

    private void cleanupTempFile(Path file) {
        try {
            Files.deleteIfExists(file);
        } catch (IOException e) {
            log.warn("Failed to delete temporary report file {}: {}", file, e.getMessage());
        }
    }

    private ReportJob markFailed(ReportJob job, String message, Exception cause) {
        log.error("{}: jobId={}", message, job.getId(), cause);
        job.setStatus(ReportJobStatus.FAILED);
        job.setErrorMessage(message + ": " + cause.getMessage());
        return reportJobRepository.save(job);
    }
}