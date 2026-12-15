package dev.enzo.giacpe.alert.casehistory.infrastructure.web;

import dev.enzo.giacpe.alert.casehistory.application.ArchiveCase;
import dev.enzo.giacpe.alert.casehistory.application.ArchiveCaseFilter;
import dev.enzo.giacpe.alert.casehistory.application.CaseArchiveService;
import dev.enzo.giacpe.alert.domain.model.Alert.Priority;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@RestController
class CaseArchiveController {

    private final CaseArchiveService archives;

    CaseArchiveController(CaseArchiveService archives) {
        this.archives = archives;
    }

    @GetMapping("/api/cases/archived")
    ResponseEntity<List<ArchiveCase>> listArchived(@ModelAttribute Filters filters) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(archives.listArchived(filters.toFilter()));
    }

    @GetMapping("/api/cases/archive-candidates")
    ResponseEntity<List<ArchiveCase>> listCandidates(@ModelAttribute Filters filters) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(archives.listCandidates(filters.toFilter()));
    }

    record Filters(ArchiveCase.Type type, ArchiveCase.Status status, String detectionType,
                   Priority priority, Instant from, Instant to) {

        private ArchiveCaseFilter toFilter() {
            return new ArchiveCaseFilter(type, status, detectionType, priority, from, to);
        }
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
