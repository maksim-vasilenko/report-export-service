package com.otoil.reporting.export.integration;

import com.otoil.reporting.export.domain.ReportJob;
import com.otoil.reporting.export.domain.ReportJobStatus;
import com.otoil.reporting.export.domain.ReportType;
import com.otoil.reporting.export.repository.ReportJobRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;


@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@ActiveProfiles("test")
@Testcontainers
class ReportJobRepositoryIT {

    @Container
    static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>(DockerImageName.parse("postgres:16-alpine"));

    @DynamicPropertySource
    static void registerPostgresProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @Autowired
    private ReportJobRepository reportJobRepository;

    @Test
    void findByReportTypeAndPeriod_returnsSavedJob() {
        ReportJob job = newJob(LocalDate.of(2026, 6, 1));
        reportJobRepository.save(job);

        var found = reportJobRepository.findByReportTypeAndPeriodStartAndPeriodEnd(
                ReportType.DAILY_PRODUCTION, LocalDate.of(2026, 6, 1),
                LocalDate.of(2026, 6, 1));

        assertThat(found).isPresent();
        assertThat(found.get().getStatus()).isEqualTo(ReportJobStatus.PENDING);
    }

    @Test
    void uniqueConstraint_preventsDuplicateJobForSamePeriod() {
        LocalDate date = LocalDate.of(2026, 6, 2);
        reportJobRepository.saveAndFlush(newJob(date));

        assertThatThrownBy(() -> reportJobRepository.saveAndFlush(newJob(date)))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    private ReportJob newJob(LocalDate date) {
        ReportJob job = new ReportJob();
        job.setReportType(ReportType.DAILY_PRODUCTION);
        job.setPeriodStart(date);
        job.setPeriodEnd(date);
        job.setStatus(ReportJobStatus.PENDING);
        job.setAttemptCount(0);
        return job;
    }
}
