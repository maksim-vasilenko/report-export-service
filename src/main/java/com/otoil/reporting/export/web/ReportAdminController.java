package com.otoil.reporting.export.web;

import com.otoil.reporting.export.domain.ReportJob;
import com.otoil.reporting.export.service.ReportGenerationService;
import com.otoil.reporting.export.web.dto.ReportJobResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.util.UUID;

@RestController
@RequestMapping("/api/admin/reports")
@RequiredArgsConstructor
public class ReportAdminController {

    private final ReportGenerationService reportGenerationService;

    @PostMapping("/daily")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public ReportJobResponse triggerDailyReport(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {

        if (date.isAfter(LocalDate.now())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Date cannot be in the future: " + date);
        }

        ReportJob job = reportGenerationService.getOrCreateDailyJob(date);
        reportGenerationService.generateAndSubmitAsync(date);
        return ReportJobResponse.from(job);
    }

    @GetMapping("/{jobId}")
    public ReportJobResponse getJob(@PathVariable UUID jobId) {
        return reportGenerationService.findJob(jobId)
                .map(ReportJobResponse::from)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                        "Report job not found: " + jobId));
    }
}