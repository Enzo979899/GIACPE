package dev.enzo.giacpe.alert.casehistory.infrastructure.web;

import dev.enzo.giacpe.alert.casehistory.application.CaseArchiveService;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
class CaseArchiveController {

    private final CaseArchiveService archives;

    CaseArchiveController(CaseArchiveService archives) {
        this.archives = archives;
    }

    @PostMapping("/api/alerts/{id}/archive")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void archiveAlert(@PathVariable UUID id) {
        archives.archiveAlert(id);
    }

    @PostMapping("/api/incidents/{id}/archive")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void archiveIncident(@PathVariable UUID id) {
        archives.archiveIncident(id);
    }
}
