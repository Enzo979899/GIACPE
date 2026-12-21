package dev.enzo.giacpe.videoanalysis.infrastructure.web;

import dev.enzo.giacpe.videoanalysis.application.UnassociatedEvidenceService;
import dev.enzo.giacpe.videoanalysis.application.port.UnassociatedEvidenceRepository.Metadata;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;
import java.util.List;
import java.util.UUID;

@RestController
class UnassociatedEvidenceController {
    private final UnassociatedEvidenceService evidence;
    UnassociatedEvidenceController(UnassociatedEvidenceService evidence) { this.evidence = evidence; }

    @GetMapping("/api/video-analysis/jobs/{jobId}/unassociated-evidence")
    ResponseEntity<List<Metadata>> list(@PathVariable UUID jobId) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(evidence.list(jobId));
    }

    @GetMapping("/api/video-analysis/jobs/{jobId}/unassociated-evidence/{evidenceId}/content")
    ResponseEntity<ByteArrayResource> content(@PathVariable UUID jobId, @PathVariable UUID evidenceId) {
        var entry = evidence.content(jobId, evidenceId);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"evidence.bin\"")
                .header("X-Content-Type-Options", "nosniff").contentType(MediaType.APPLICATION_OCTET_STREAM)
                .body(new ByteArrayResource(entry.content()));
    }
}
