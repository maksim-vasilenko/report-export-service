package com.otoil.reporting.export.service.portal;

import com.otoil.reporting.export.domain.ReportJob;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import io.github.resilience4j.retry.annotation.Retry;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

@Slf4j
@Component
public class RegulatoryPortalClient {

    private static final String RESILIENCE4J_INSTANCE = "regulatoryPortal";
    private static final String SUBMIT_URI = "/api/v1/reports";
    private final RestClient restClient;

    public RegulatoryPortalClient(RestClient.Builder restClientBuilder,
                                   @Value("${app.regulatory-portal.base-url}") String baseUrl) {
        this.restClient = restClientBuilder.baseUrl(baseUrl).build();
    }

    @Retry(name = RESILIENCE4J_INSTANCE)
    @CircuitBreaker(name = RESILIENCE4J_INSTANCE, fallbackMethod = "submitFallback")
    public RegulatoryPortalSubmissionResult submit(ReportJob job) {
        log.info("Submitting report {} to the regulatory portal", job.getId());

        SubmissionRequest body = new SubmissionRequest(
                job.getId().toString(),
                job.getReportType().name(),
                job.getPeriodStart().toString(),
                job.getPeriodEnd().toString(),
                job.getS3ObjectKey()
        );

        try {
            RegulatoryPortalSubmissionResult result = restClient.post()
                    .uri(SUBMIT_URI)
                    .body(body)
                    .retrieve()
                    .body(RegulatoryPortalSubmissionResult.class);

            log.info("Report {} accepted by the portal, submissionId={}",
                    job.getId(), result == null ? null : result.submissionId());
            return result;
        } catch (RestClientResponseException e) {
            throw new RegulatoryPortalException(
                    "Portal returned an error: HTTP " + e.getStatusCode().value(), e);
        } catch (Exception e) {
            throw new RegulatoryPortalException("Connection error with the portal", e);
        }
    }

    private RegulatoryPortalSubmissionResult submitFallback(ReportJob job, Throwable t) {
        throw new RegulatoryPortalException("Regulatory portal is unavailable", t);
    }

    private record SubmissionRequest(
            String jobId,
            String reportType,
            String periodStart,
            String periodEnd,
            String s3ObjectKey
    ) {
    }
}