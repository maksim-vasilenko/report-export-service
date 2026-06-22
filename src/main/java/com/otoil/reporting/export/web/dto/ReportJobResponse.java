package com.otoil.reporting.export.web.dto;

import com.otoil.reporting.export.domain.ReportJob;
import com.otoil.reporting.export.domain.ReportJobStatus;

import java.time.LocalDate;
import java.util.UUID;

public record ReportJobResponse(
        UUID jobId,
        LocalDate periodStart,
        LocalDate periodEnd,
        ReportJobStatus status,
        String s3ObjectKey,
        String externalSubmissionId,
        String errorMessage
) {
    public static ReportJobResponse from(ReportJob job) {
        return new ReportJobResponse(
                job.getId(),
                job.getPeriodStart(),
                job.getPeriodEnd(),
                job.getStatus(),
                job.getS3ObjectKey(),
                job.getExternalSubmissionId(),
                job.getErrorMessage()
        );
    }
}