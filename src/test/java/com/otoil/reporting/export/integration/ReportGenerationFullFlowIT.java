package com.otoil.reporting.export.integration;

import com.github.tomakehurst.wiremock.core.WireMockConfiguration;
import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import com.otoil.reporting.export.domain.ProductionRecord;
import com.otoil.reporting.export.domain.ReportJob;
import com.otoil.reporting.export.domain.ReportJobStatus;
import com.otoil.reporting.export.repository.ProductionRecordRepository;
import com.otoil.reporting.export.repository.ReportJobRepository;
import com.otoil.reporting.export.service.ReportGenerationService;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.containers.localstack.LocalStackContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.CreateBucketRequest;

import java.math.BigDecimal;
import java.time.LocalDate;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.assertj.core.api.Assertions.assertThat;


@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@ActiveProfiles("test")
@Testcontainers
class ReportGenerationFullFlowIT {

    private static final String BUCKET = "test-bucket";

    @Container
    static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>(DockerImageName.parse("postgres:16-alpine"));

    @Container
    static final LocalStackContainer LOCALSTACK =
            new LocalStackContainer(DockerImageName.parse("localstack/localstack:3"))
                    .withServices(LocalStackContainer.Service.S3);

    @RegisterExtension
    static WireMockExtension WIRE_MOCK = WireMockExtension.newInstance()
            .options(WireMockConfiguration.wireMockConfig().dynamicPort())
            .build();

    @DynamicPropertySource
    static void registerProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);

        registry.add("app.aws.s3.endpoint-override",
                () -> LOCALSTACK.getEndpointOverride(LocalStackContainer.Service.S3).toString());
        registry.add("app.aws.region", LOCALSTACK::getRegion);
        registry.add("app.aws.access-key", LOCALSTACK::getAccessKey);
        registry.add("app.aws.secret-key", LOCALSTACK::getSecretKey);
        registry.add("app.aws.s3.bucket-name", () -> BUCKET);

        registry.add("app.regulatory-portal.base-url", () -> WIRE_MOCK.baseUrl());
    }

    @BeforeAll
    static void createBucket() {
        try (S3Client s3Client = S3Client.builder()
                .endpointOverride(LOCALSTACK.getEndpointOverride(LocalStackContainer.Service.S3))
                .region(Region.of(LOCALSTACK.getRegion()))
                .credentialsProvider(StaticCredentialsProvider.create(
                        AwsBasicCredentials.create(LOCALSTACK.getAccessKey(), LOCALSTACK.getSecretKey())))
                .forcePathStyle(true)
                .build()) {
            s3Client.createBucket(CreateBucketRequest.builder().bucket(BUCKET).build());
        }
    }

    @Autowired
    private ReportGenerationService reportGenerationService;
    @Autowired
    private ProductionRecordRepository productionRecordRepository;
    @Autowired
    private ReportJobRepository reportJobRepository;

    @Test
    void generateAndSubmitDailyReport_happyPath_endsUpSubmitted() {
        LocalDate date = LocalDate.of(2026, 6, 10);
        productionRecordRepository.save(sampleRecord("W-900", date));
        productionRecordRepository.save(sampleRecord("W-901", date));

        WIRE_MOCK.stubFor(post(urlEqualTo("/api/v1/reports"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody("{\"submissionId\":\"ext-999\",\"acceptedStatus\":\"ACCEPTED\"}")));

        ReportJob job = reportGenerationService.generateAndSubmitDailyReport(date);

        assertThat(job.getStatus()).isEqualTo(ReportJobStatus.SUBMITTED);
        assertThat(job.getS3ObjectKey()).isNotBlank();
        assertThat(job.getExternalSubmissionId()).isEqualTo("ext-999");

        ReportJob reloaded = reportJobRepository.findById(job.getId()).orElseThrow();
        assertThat(reloaded.getStatus()).isEqualTo(ReportJobStatus.SUBMITTED);
    }

    @Test
    void generateAndSubmitDailyReport_isIdempotent_secondCallDoesNotResubmit() {
        LocalDate date = LocalDate.of(2026, 6, 11);
        productionRecordRepository.save(sampleRecord("W-902", date));

        WIRE_MOCK.stubFor(post(urlEqualTo("/api/v1/reports"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody("{\"submissionId\":\"ext-1000\",\"acceptedStatus\":\"ACCEPTED\"}")));

        reportGenerationService.generateAndSubmitDailyReport(date);
        reportGenerationService.generateAndSubmitDailyReport(date);

        WIRE_MOCK.verify(1, postRequestedFor(urlEqualTo("/api/v1/reports")));
    }

    private ProductionRecord sampleRecord(String wellCode, LocalDate date) {
        return ProductionRecord.builder()
                .wellCode(wellCode)
                .fieldName("Test field")
                .measurementDate(date)
                .oilVolumeTons(new BigDecimal("100.000"))
                .waterCutPercent(new BigDecimal("20.00"))
                .build();
    }
}
