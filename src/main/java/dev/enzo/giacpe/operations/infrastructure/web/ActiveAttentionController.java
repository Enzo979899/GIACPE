package dev.enzo.giacpe.operations.infrastructure.web;

import dev.enzo.giacpe.operations.application.ActiveAttentionEntry.Priority;
import dev.enzo.giacpe.operations.application.ActiveAttentionEntry;
import dev.enzo.giacpe.operations.application.ActiveAttentionFilter;
import dev.enzo.giacpe.operations.application.ListActiveAttention;
import dev.enzo.giacpe.operations.application.port.ActiveAttentionQuery.PendingReport;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@RestController
class ActiveAttentionController {

    private final ListActiveAttention attention;

    ActiveAttentionController(ListActiveAttention attention) {
        this.attention = attention;
    }

    @GetMapping("/api/dashboard/active-attention")
    ResponseEntity<List<ActiveAttentionResponse>> list(
            @RequestParam(required = false) ActiveAttentionEntry.Type type,
            @RequestParam(required = false) Priority priority,
            @RequestParam(required = false) ActiveAttentionEntry.Status status,
            @RequestParam(required = false) UUID zoneId,
            @RequestParam(required = false) UUID cameraId,
            @RequestParam(required = false) Instant from,
            @RequestParam(required = false) Instant to) {
        var filter = new ActiveAttentionFilter(type, priority, status, zoneId, cameraId, from, to);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(attention.list(filter).stream().map(ActiveAttentionResponse::from).toList());
    }

    @GetMapping("/api/dashboard/summary")
    ResponseEntity<SummaryResponse> summary() {
        var summary = attention.summary();
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(new SummaryResponse(summary.pendingAlerts(), summary.activeIncidents(),
                        summary.reports().size(), summary.reports()));
    }

    @GetMapping("/api/map/markers")
    ResponseEntity<List<MarkerResponse>> markers() {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(attention.markers().stream().map(MarkerResponse::from).toList());
    }

    record SummaryResponse(long pendingAlerts, long activeIncidents, int pendingHumanReports,
                           List<PendingReport> pendingReports) {}

    record MarkerResponse(UUID cameraId, int total, String maxPriority, List<ActiveAttentionResponse> members) {

        private static MarkerResponse from(ListActiveAttention.CameraMarker marker) {
            return new MarkerResponse(marker.cameraId(), marker.members().size(),
                    marker.maxPriority().name(),
                    marker.members().stream().map(ActiveAttentionResponse::from).toList());
        }
    }
}
