package dev.enzo.giacpe.videoanalysis.infrastructure.web;

import dev.enzo.giacpe.shared.application.ApplicationException;
import dev.enzo.giacpe.videoanalysis.application.VideoAnalysisService;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/video-analysis/jobs/{id}/detections")
public class VisualDetectionController {
    public record VisualStatus(boolean available, boolean complete, int batches) {}
    private final VideoAnalysisService jobs;
    private final JdbcClient jdbc;
    private final JsonMapper json;

    public VisualDetectionController(VideoAnalysisService jobs, JdbcClient jdbc, JsonMapper json) {
        this.jobs = jobs;
        this.jdbc = jdbc;
        this.json = json;
    }

    @PutMapping("/{sequence}")
    public ResponseEntity<Void> save(@PathVariable UUID id, @PathVariable int sequence,
                                     @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization,
                                     @RequestBody JsonNode payload) {
        String token = authorization != null && authorization.startsWith("Bearer ")
                ? authorization.substring(7) : null;
        if (jobs.authenticateJobToken(id, token).isEmpty()) {
            throw new ApplicationException(ApplicationException.Kind.FORBIDDEN, "Invalid analysis job token");
        }
        if (sequence < 0 || payload == null || !payload.isArray() || payload.size() > 200
                || payload.toString().length() > 65536) {
            throw new ApplicationException(ApplicationException.Kind.INVALID_INPUT, "Invalid visual detection batch");
        }
        for (JsonNode item : payload) {
            if (!item.has("second") || !item.has("box") || !item.has("type") || !item.has("model")
                    || !item.get("second").isNumber() || !Double.isFinite(item.get("second").asDouble())
                    || item.get("second").asDouble() < 0
                    || !item.get("type").isTextual() || item.get("type").asString().isBlank()
                    || item.get("type").asString().length() > 40
                    || !item.get("model").isTextual() || item.get("model").asString().isBlank()
                    || item.get("model").asString().length() > 100
                    || !item.get("box").isArray() || item.get("box").size() != 4
                    || (item.hasNonNull("id") && (!item.get("id").isTextual()
                        || item.get("id").asString().length() > 64))
                    || (item.hasNonNull("frame") && (!item.get("frame").isIntegralNumber()
                        || item.get("frame").asLong() < 0))
                    || (item.hasNonNull("confidence") && (!item.get("confidence").isNumber()
                        || !Double.isFinite(item.get("confidence").asDouble())
                        || item.get("confidence").asDouble() < 0 || item.get("confidence").asDouble() > 1))) {
                throw new ApplicationException(ApplicationException.Kind.INVALID_INPUT, "Invalid visual detection");
            }
            for (JsonNode coordinate : item.get("box")) {
                if (!coordinate.isNumber() || !Double.isFinite(coordinate.asDouble())
                        || coordinate.asDouble() < 0 || coordinate.asDouble() > 1) {
                    throw new ApplicationException(ApplicationException.Kind.INVALID_INPUT, "Invalid visual detection box");
                }
            }
            var box = item.get("box");
            if (box.get(0).asDouble() >= box.get(2).asDouble()
                    || box.get(1).asDouble() >= box.get(3).asDouble()) {
                throw new ApplicationException(ApplicationException.Kind.INVALID_INPUT, "Invalid visual detection box");
            }
        }
        String value = payload.toString();
        int written = jdbc.sql("""
                INSERT INTO video_analysis.visual_detection_batches (job_id, sequence, payload)
                VALUES (:id, :sequence, CAST(:payload AS jsonb))
                ON CONFLICT (job_id, sequence) DO NOTHING
                """).param("id", id).param("sequence", sequence).param("payload", value).update();
        if (written == 0) {
            String existing = jdbc.sql("""
                    SELECT payload::text FROM video_analysis.visual_detection_batches
                    WHERE job_id = :id AND sequence = :sequence
                    """).param("id", id).param("sequence", sequence).query(String.class).single();
            if (!json.readTree(existing).equals(payload)) {
                throw new ApplicationException(ApplicationException.Kind.CONFLICT, "Visual detection batch differs");
            }
        }
        return ResponseEntity.noContent().build();
    }

    @GetMapping
    public ResponseEntity<List<JsonNode>> list(@PathVariable UUID id,
            @RequestParam(required = false) Long fromMs, @RequestParam(required = false) Long toMs) {
        jobs.find(id);
        if ((fromMs != null && fromMs < 0) || (toMs != null && toMs < 0)
                || (fromMs != null && toMs != null && fromMs > toMs)) {
            throw new ApplicationException(ApplicationException.Kind.INVALID_INPUT, "Invalid detection interval");
        }
        List<JsonNode> result = new ArrayList<>();
        for (String value : jdbc.sql("""
                SELECT payload::text FROM video_analysis.visual_detection_batches
                WHERE job_id = :id ORDER BY sequence
                """).param("id", id).query(String.class).list()) {
            for (JsonNode item : json.readTree(value)) {
                long atMs = Math.round(item.get("second").asDouble() * 1000);
                if ((fromMs == null || atMs >= fromMs) && (toMs == null || atMs <= toMs)) result.add(item);
            }
        }
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(result);
    }

    @GetMapping("/status")
    public ResponseEntity<VisualStatus> status(@PathVariable UUID id) {
        var job = jobs.find(id);
        int batches = jdbc.sql("SELECT count(*) FROM video_analysis.visual_detection_batches WHERE job_id = :id")
                .param("id", id).query(Integer.class).single();
        int progress = jdbc.sql("SELECT count(*) FROM video_analysis.visual_progress_events WHERE job_id = :id")
                .param("id", id).query(Integer.class).single();
        boolean available = progress > 0 || batches > 0;
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(new VisualStatus(available, available && job.status().name().equals("SUCCEEDED"), batches));
    }
}
