package dev.enzo.giacpe.videoanalysis.infrastructure.web;

import dev.enzo.giacpe.shared.application.ApplicationException;
import dev.enzo.giacpe.videoanalysis.application.VideoAnalysisService;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/video-analysis/jobs/{id}")
public class VisualProgressController {
    private final VideoAnalysisService jobs;
    private final JdbcClient jdbc;

    public VisualProgressController(VideoAnalysisService jobs, JdbcClient jdbc) {
        this.jobs = jobs;
        this.jdbc = jdbc;
    }

    public record ProgressUpdate(int sequence, String model, String phase, double processedSecond) {}
    public record ProgressEvent(long id, UUID jobId, int sequence, String model, String phase, double processedSecond) {}

    @PutMapping("/progress")
    public ResponseEntity<Void> save(@PathVariable UUID id,
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @RequestBody ProgressUpdate update) {
        String token = authorization != null && authorization.startsWith("Bearer ")
                ? authorization.substring(7) : null;
        if (jobs.authenticateJobToken(id, token).isEmpty()) {
            throw new ApplicationException(ApplicationException.Kind.FORBIDDEN, "Invalid analysis job token");
        }
        if (update.sequence() < 0 || update.model() == null || update.model().isBlank()
                || update.model().length() > 100 || update.phase() == null
                || !List.of("STARTED", "RUNNING", "COMPLETED", "CONTEXT").contains(update.phase())
                || !Double.isFinite(update.processedSecond()) || update.processedSecond() < 0) {
            throw new ApplicationException(ApplicationException.Kind.INVALID_INPUT, "Invalid analysis progress");
        }
        int written = jdbc.sql("""
                INSERT INTO video_analysis.visual_progress_events
                    (job_id, sequence, model, phase, processed_second)
                SELECT :id, :sequence, :model, :phase, :second
                WHERE EXISTS (SELECT 1 FROM video_analysis.jobs
                              WHERE id = :id AND status IN ('RUNNING', 'DISPATCHED'))
                ON CONFLICT (job_id, sequence) DO NOTHING
                """).param("id", id).param("sequence", update.sequence())
                .param("model", update.model()).param("phase", update.phase())
                .param("second", update.processedSecond()).update();
        if (written == 0) {
            var existing = jdbc.sql("""
                    SELECT model, phase, processed_second
                    FROM video_analysis.visual_progress_events
                    WHERE job_id = :id AND sequence = :sequence
                    """).param("id", id).param("sequence", update.sequence())
                    .query((row, number) -> new ProgressUpdate(update.sequence(),
                            row.getString("model"), row.getString("phase"),
                            row.getDouble("processed_second"))).optional();
            if (existing.isPresent() && !existing.get().equals(update)) {
                throw new ApplicationException(ApplicationException.Kind.CONFLICT, "Analysis progress event differs");
            }
        }
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/events")
    public SseEmitter events(@PathVariable UUID id,
            @RequestHeader(value = "Last-Event-ID", required = false) String lastEventId) {
        jobs.find(id);
        long from = 0;
        if (lastEventId != null) {
            try { from = Math.max(0, Long.parseLong(lastEventId)); }
            catch (NumberFormatException ignored) { }
        }
        long initialCursor = from;
        SseEmitter emitter = new SseEmitter(60_000L);
        Thread.ofVirtual().start(() -> {
            long cursor = initialCursor;
            try {
                for (int tick = 0; tick < 55; tick++) {
                    var events = jdbc.sql("""
                            SELECT id, sequence, model, phase, processed_second
                            FROM video_analysis.visual_progress_events
                            WHERE job_id = :job AND id > :cursor
                            ORDER BY id LIMIT 100
                            """).param("job", id).param("cursor", cursor)
                            .query((row, number) -> new ProgressEvent(row.getLong("id"), id,
                                    row.getInt("sequence"), row.getString("model"),
                                    row.getString("phase"), row.getDouble("processed_second"))).list();
                    for (var event : events) {
                        emitter.send(SseEmitter.event().id(Long.toString(event.id()))
                                .name("progress").data(event));
                        cursor = event.id();
                    }
                    if (events.isEmpty()) emitter.send(SseEmitter.event().comment("keepalive"));
                    String status = jdbc.sql("SELECT status FROM video_analysis.jobs WHERE id = :id")
                            .param("id", id).query(String.class).optional().orElse("FAILED");
                    if (List.of("SUCCEEDED", "FAILED").contains(status)) {
                        emitter.send(SseEmitter.event().name("complete").data(status));
                        break;
                    }
                    Thread.sleep(1000);
                }
                emitter.complete();
            } catch (Exception disconnected) {
                emitter.complete();
            }
        });
        return emitter;
    }
}
