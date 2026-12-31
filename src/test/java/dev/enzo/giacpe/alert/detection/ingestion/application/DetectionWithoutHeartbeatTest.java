package dev.enzo.giacpe.alert.detection.ingestion.application;

import dev.enzo.giacpe.alert.detection.application.port.DetectionCameraLookup;
import dev.enzo.giacpe.alert.detection.communication.application.port.IngestionCommunication;
import dev.enzo.giacpe.alert.detection.ingestion.application.port.DetectionEventRepository;
import dev.enzo.giacpe.alert.detection.ingestion.application.port.DetectionIngestionNotifier;
import dev.enzo.giacpe.alert.detection.ingestion.domain.model.DetectionEvent;
import dev.enzo.giacpe.alert.evidence.application.port.CaptureRecorder;
import dev.enzo.giacpe.alert.review.application.port.AlertReviewRepository;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

class DetectionWithoutHeartbeatTest {
    @Test
    void startDoesNotRequireOrStartMonitoringWhenDisabled() {
        var events = mock(DetectionEventRepository.class);
        var cameras = mock(DetectionCameraLookup.class);
        var communication = mock(IngestionCommunication.class);
        var evidence = mock(CaptureRecorder.class);
        var cameraId = UUID.randomUUID();
        var timestamp = Instant.parse("2026-01-01T00:00:00Z");
        when(cameras.lockById(cameraId)).thenReturn(Optional.of(new DetectionCameraLookup.Origin(true)));
        when(events.findByEventId(any())).thenReturn(Optional.empty());
        when(events.findLatest(any())).thenReturn(Optional.empty());
        var service = new DetectionIngestionService(events, cameras, mock(AlertReviewRepository.class),
                communication, mock(DetectionIngestionNotifier.class), Clock.fixed(timestamp, ZoneOffset.UTC),
                evidence, false);
        var event = new DetectionEvent(UUID.randomUUID(), UUID.randomUUID(), DetectionEvent.Kind.INICIO,
                1, cameraId, "GUN", null, timestamp, null, false, null);

        assertFalse(service.ingest(event, cameraId).replay());
        verifyNoInteractions(communication);
        verify(events).insertStart(any(), any(), any());
    }

    @Test
    void enabledMonitoringStillRejectsExpiredConnection() {
        var events = mock(DetectionEventRepository.class);
        var cameras = mock(DetectionCameraLookup.class);
        var communication = mock(IngestionCommunication.class);
        var cameraId = UUID.randomUUID();
        var timestamp = Instant.parse("2026-01-01T00:00:00Z");
        when(cameras.lockById(cameraId)).thenReturn(Optional.of(new DetectionCameraLookup.Origin(true)));
        when(events.findByEventId(any())).thenReturn(Optional.empty());
        when(events.findLatest(any())).thenReturn(Optional.empty());
        when(communication.findConnection(cameraId)).thenReturn(Optional.of(
                new IngestionCommunication.Connection(timestamp.minusSeconds(1), null)));
        var service = new DetectionIngestionService(events, cameras, mock(AlertReviewRepository.class),
                communication, mock(DetectionIngestionNotifier.class), Clock.fixed(timestamp, ZoneOffset.UTC),
                mock(CaptureRecorder.class), true);
        var event = new DetectionEvent(UUID.randomUUID(), UUID.randomUUID(), DetectionEvent.Kind.INICIO,
                1, cameraId, "GUN", null, timestamp, null, false, null);

        assertThrows(RuntimeException.class, () -> service.ingest(event, cameraId));
        verify(events, never()).insertStart(any(), any(), any());
    }
}
