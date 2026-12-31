package dev.enzo.giacpe.alert.incident.report.infrastructure.web;

import dev.enzo.giacpe.alert.incident.report.application.IncidentReportService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.UUID;

@RestController
@RequestMapping("/api/incidents/{id}/report")
public class IncidentReportController {

    private final IncidentReportService reports;

    public IncidentReportController(IncidentReportService reports) {
        this.reports = reports;
    }

    @GetMapping
    public ReportResponse detail(@PathVariable UUID id) {
        return ReportResponse.from(reports.detail(id));
    }

    @PutMapping
    public ReportResponse complete(@PathVariable UUID id, @Valid @RequestBody ReportRequest request) {
        return ReportResponse.from(reports.complete(id, request.content()));
    }

    @DeleteMapping("/human")
    public ReportResponse deleteHuman(@PathVariable UUID id) {
        return ReportResponse.from(reports.deleteHuman(id));
    }

    @DeleteMapping("/automatic")
    public ReportResponse deleteAutomatic(@PathVariable UUID id) {
        return ReportResponse.from(reports.deleteAutomatic(id));
    }

    public record ReportRequest(@NotBlank String content) {}

    public record ReportResponse(UUID incidentId, UUID alertId, String status, String aiReport,
                                 UUID authorId, String content, Instant completedAt) {

        private static ReportResponse from(IncidentReportService.Document document) {
            var report = document.report();
            return report == null
                    ? new ReportResponse(document.incidentId(), document.alertId(), document.status().name(),
                        document.aiReport(), null, null, null)
                    : new ReportResponse(document.incidentId(), document.alertId(), document.status().name(),
                            document.aiReport(), report.authorId(), report.content(), report.completedAt());
        }
    }
}
