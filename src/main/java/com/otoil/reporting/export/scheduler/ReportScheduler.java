package com.otoil.reporting.export.scheduler;

import com.otoil.reporting.export.service.ReportGenerationService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDate;

@Slf4j
@Component
@RequiredArgsConstructor
public class ReportScheduler {

    private final ReportGenerationService reportGenerationService;

    @Scheduled(cron = "${app.scheduler.daily-report-cron:0 30 1 * * *}")
    public void runDailyProductionReport() {
        LocalDate reportDate = LocalDate.now().minusDays(1);
        log.info("Triggering daily production report for {}", reportDate);
        reportGenerationService.generateAndSubmitAsync(reportDate);
    }
}