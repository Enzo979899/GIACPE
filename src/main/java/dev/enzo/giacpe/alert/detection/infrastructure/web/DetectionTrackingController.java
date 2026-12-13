package dev.enzo.giacpe.alert.detection.infrastructure.web;

import dev.enzo.giacpe.alert.detection.tracking.application.DetectionTrackingService;
import dev.enzo.giacpe.alert.detection.tracking.application.DetectionTrackingService.EndRequest;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
class DetectionTrackingController {

    static final String END_REQUESTS_PATH = "/api/detection-tracking/end-requests";

    private final DetectionTrackingService tracking;
    private final DetectionCredentials credentials;

    DetectionTrackingController(DetectionTrackingService tracking, DetectionCredentials credentials) {
        this.tracking = tracking;
        this.credentials = credentials;
    }

    @GetMapping(END_REQUESTS_PATH)
    ResponseEntity<List<EndRequest>> pendingEndRequests(
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization) {
        var cameraId = credentials.authenticate(authorization);
        if (cameraId.isEmpty()) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .header(HttpHeaders.WWW_AUTHENTICATE, "Bearer").build();
        }
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(tracking.pendingEndRequests(cameraId.get()));
    }
}
