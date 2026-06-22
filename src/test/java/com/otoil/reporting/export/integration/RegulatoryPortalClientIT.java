package com.otoil.reporting.export.integration;

import com.github.tomakehurst.wiremock.core.WireMockConfiguration;
import com.github.tomakehurst.wiremock.stubbing.Scenario;
import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import com.otoil.reporting.export.domain.ReportJob;
import com.otoil.reporting.export.domain.ReportJobStatus;
import com.otoil.reporting.export.domain.ReportType;
import com.otoil.reporting.export.service.portal.RegulatoryPortalClient;
import com.otoil.reporting.export.service.portal.RegulatoryPortalException;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import java.time.LocalDate;
import java.util.UUID;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@ActiveProfiles("test")
@Testcontainers
class RegulatoryPortalClientIT {

    @Container
    static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>(DockerImageName.parse("postgres:16-alpine"));

    @RegisterExtension
    static WireMockExtension WIRE_MOCK = WireMockExtension.newInstance()
            .options(WireMockConfiguration.wireMockConfig().dynamicPort())
            .build();

    @DynamicPropertySource
    static void registerProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("app.regulatory-portal.base-url", WIRE_MOCK::baseUrl);
    }

    @Autowired
    private RegulatoryPortalClient regulatoryPortalClient;

    @Autowired
    private CircuitBreakerRegistry circuitBreakerRegistry;

    @BeforeEach
    void resetCircuitBreaker() {
        circuitBreakerRegistry.circuitBreaker("regulatoryPortal").reset();
    }

    @Test
    void submit_retriesOnTransientErrorAndEventuallySucceeds() {
        WIRE_MOCK.stubFor(post(urlEqualTo("/api/v1/reports"))
                .inScenario("retry")
                .whenScenarioStateIs(Scenario.STARTED)
                .willReturn(aResponse().withStatus(503))
                .willSetStateTo("second-attempt"));

        WIRE_MOCK.stubFor(post(urlEqualTo("/api/v1/reports"))
                .inScenario("retry")
                .whenScenarioStateIs("second-attempt")
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody("{\"submissionId\":\"ext-123\",\"acceptedStatus\":\"ACCEPTED\"}")));

        var result = regulatoryPortalClient.submit(sampleJob());

        assertThat(result.submissionId()).isEqualTo("ext-123");
        WIRE_MOCK.verify(2, postRequestedFor(urlEqualTo("/api/v1/reports")));
    }

    @Test
    void submit_throwsAfterAllRetriesExhausted() {
        WIRE_MOCK.stubFor(post(urlEqualTo("/api/v1/reports"))
                .willReturn(aResponse().withStatus(500)));

        assertThatThrownBy(() -> regulatoryPortalClient.submit(sampleJob()))
                .isInstanceOf(RegulatoryPortalException.class);

        // max-attempts: 3 in application-test.yaml
        WIRE_MOCK.verify(3, postRequestedFor(urlEqualTo("/api/v1/reports")));
    }

    private ReportJob sampleJob() {
        ReportJob job = new ReportJob();
        job.setId(UUID.randomUUID());
        job.setReportType(ReportType.DAILY_PRODUCTION);
        job.setPeriodStart(LocalDate.of(2026, 6, 1));
        job.setPeriodEnd(LocalDate.of(2026, 6, 1));
        job.setStatus(ReportJobStatus.COMPLETED);
        job.setS3ObjectKey("reports/daily_production/2026-06-01.xlsx");
        return job;
    }
}