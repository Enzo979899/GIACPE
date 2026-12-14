package dev.enzo.giacpe.alert.casehistory.infrastructure.web;

import dev.enzo.giacpe.alert.casehistory.application.CaseHistoryService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
public class CaseHistoryController {

    private final CaseHistoryService history;

    public CaseHistoryController(CaseHistoryService history) {
        this.history = history;
    }

    @GetMapping("/api/alerts/{id}/history")
    public CaseHistoryResponse forAlert(@PathVariable UUID id) {
        return CaseHistoryResponse.from(history.forAlert(id));
    }

    @GetMapping("/api/incidents/{id}/history")
    public CaseHistoryResponse forIncident(@PathVariable UUID id) {
        return CaseHistoryResponse.from(history.forIncident(id));
    }
}
