package com.otoil.reporting.export.service.portal;

public record RegulatoryPortalSubmissionResult(
        String submissionId,
        AcceptedStatus acceptedStatus
) {
}