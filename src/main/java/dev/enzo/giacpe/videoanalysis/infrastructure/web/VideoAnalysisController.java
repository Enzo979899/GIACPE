package dev.enzo.giacpe.videoanalysis.infrastructure.web;

import dev.enzo.giacpe.videoanalysis.application.VideoAnalysisService;
import dev.enzo.giacpe.videoanalysis.domain.model.AnalysisJob;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;
import tools.jackson.databind.JsonNode;

import java.util.UUID;
import java.util.List;

@RestController
public class VideoAnalysisController {

    private final VideoAnalysisService service;

    VideoAnalysisController(VideoAnalysisService service) {
        this.service = service;
    }

    @PostMapping(path = "/api/video-analysis/jobs", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    ResponseEntity<JobResponse> create(@RequestParam("cameraId") UUID cameraId,
                                       @RequestPart("video") MultipartFile video) throws Exception {
        return ResponseEntity.accepted().body(JobResponse.from(service.create(cameraId, video)));
    }

    @GetMapping("/api/video-analysis/jobs")
    ResponseEntity<List<JobResponse>> list() {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(service.findAll().stream().map(JobResponse::from).toList());
    }

    @GetMapping("/api/video-analysis/jobs/{id}")
    ResponseEntity<JobResponse> get(@PathVariable UUID id) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(JobResponse.from(service.find(id)));
    }

    @GetMapping("/api/video-analysis/jobs/{id}/video")
    ResponseEntity<StreamingResponseBody> video(@PathVariable UUID id,
                                 @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false)
                                 String authorization) {
        var token = bearer(authorization);
        var content = service.authorizeDownload(id, token);
        StreamingResponseBody body = output -> service.downloadTo(id, token, output);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .contentType(MediaType.parseMediaType(content.mediaType())).contentLength(content.sizeBytes()).body(body);
    }

    @GetMapping("/api/video-analysis/jobs/{id}/playback")
    ResponseEntity<StreamingResponseBody> playback(@PathVariable UUID id,
            @RequestHeader(value = HttpHeaders.RANGE, required = false) String range) {
        var job = service.find(id);
        long size = job.sizeBytes();
        long start = 0;
        long end = size - 1;
        if (range != null) {
            if (!range.matches("bytes=\\d+-\\d*")) {
                return ResponseEntity.status(HttpStatus.REQUESTED_RANGE_NOT_SATISFIABLE)
                        .header(HttpHeaders.CONTENT_RANGE, "bytes */" + size).build();
            }
            String[] bounds = range.substring(6).split("-", -1);
            try {
                start = Long.parseLong(bounds[0]);
                if (!bounds[1].isEmpty()) end = Math.min(end, Long.parseLong(bounds[1]));
            } catch (NumberFormatException exception) {
                return ResponseEntity.status(HttpStatus.REQUESTED_RANGE_NOT_SATISFIABLE)
                        .header(HttpHeaders.CONTENT_RANGE, "bytes */" + size).build();
            }
            if (start >= size || end < start) {
                return ResponseEntity.status(HttpStatus.REQUESTED_RANGE_NOT_SATISFIABLE)
                        .header(HttpHeaders.CONTENT_RANGE, "bytes */" + size).build();
            }
        }
        long offset = start;
        long length = end - start + 1;
        StreamingResponseBody body = output -> service.playback(id, offset, length, output);
        var response = ResponseEntity.status(range == null ? HttpStatus.OK : HttpStatus.PARTIAL_CONTENT)
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.ACCEPT_RANGES, "bytes")
                .contentType(MediaType.parseMediaType(job.mediaType()))
                .contentLength(length);
        if (range != null) response.header(HttpHeaders.CONTENT_RANGE, "bytes " + start + "-" + end + "/" + size);
        return response.body(body);
    }

    @PutMapping(path = "/api/video-analysis/jobs/{id}/status", consumes = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<Void> status(@PathVariable UUID id,
                                @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false)
                                String authorization,
                                @RequestBody StatusRequest update) {
        service.updateStatus(id, bearer(authorization), update.toUpdate());
        return ResponseEntity.noContent().build();
    }

    record StatusRequest(String status, JsonNode result, String error) {
        VideoAnalysisService.StatusUpdate toUpdate() {
            String json = result == null || result.isNull() ? null
                    : result.isTextual() ? result.asText() : result.toString();
            return new VideoAnalysisService.StatusUpdate(status, json, error);
        }
    }

    private static String bearer(String authorization) {
        return authorization != null && authorization.regionMatches(true, 0, "Bearer ", 0, 7)
                ? authorization.substring(7) : null;
    }

    record JobResponse(UUID id, UUID videoId, UUID cameraId, String fileName, String status,
                       String result, String error, java.time.Instant createdAt, java.time.Instant updatedAt) {
        static JobResponse from(AnalysisJob job) {
            return new JobResponse(job.id(), job.videoId(), job.cameraId(), job.fileName(), job.status().name(),
                    job.result(), operatorError(job), job.createdAt(), job.updatedAt());
        }

        private static String operatorError(AnalysisJob job) {
            if (job.status() != AnalysisJob.Status.FAILED) return null;
            if (job.errorMessage() != null && job.errorMessage().startsWith("DISPATCH_FAILED:")) {
                return "Could not send the video for analysis.";
            }
            return "Video analysis failed.";
        }
    }
}
