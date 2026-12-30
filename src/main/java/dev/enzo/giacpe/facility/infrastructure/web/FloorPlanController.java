package dev.enzo.giacpe.facility.infrastructure.web;

import dev.enzo.giacpe.facility.application.FloorPlanService;
import dev.enzo.giacpe.facility.application.FloorPlanService.PlanDetails;
import dev.enzo.giacpe.facility.domain.model.FloorPlan;
import dev.enzo.giacpe.facility.domain.model.FloorPlan.Floor;
import dev.enzo.giacpe.facility.domain.model.FloorPlan.Image;
import dev.enzo.giacpe.facility.domain.model.FloorPlan.Position;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.MemoryCacheImageInputStream;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.net.URI;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

@RestController
@RequestMapping("/api")
public class FloorPlanController {

    private static final long MAX_IMAGE_BYTES = 10 * 1024 * 1024;
    private static final long MAX_IMAGE_PIXELS = 25_000_000;

    private final FloorPlanService plans;

    public FloorPlanController(FloorPlanService plans) {
        this.plans = plans;
    }

    @GetMapping("/floors")
    public List<FloorResponse> floors(@RequestParam(defaultValue = "false") boolean activeOnly) {
        return plans.floors().stream().filter(floor -> !activeOnly || floor.enabled()).map(FloorResponse::from).toList();
    }

    @GetMapping("/floors/{floorId}")
    public FloorResponse floor(@PathVariable UUID floorId) {
        return FloorResponse.from(plans.floor(floorId));
    }

    @PostMapping("/floors")
    public ResponseEntity<FloorResponse> createFloor(@Valid @RequestBody FloorRequest request) {
        Floor floor = plans.createFloor(request.name());
        return ResponseEntity.created(URI.create("/api/floors/" + floor.id())).body(FloorResponse.from(floor));
    }

    @GetMapping("/floor-plans")
    public List<PlanResponse> listPlans(@RequestParam(defaultValue = "false") boolean archived) {
        return (archived ? plans.archivedPlans() : plans.plans()).stream().map(PlanResponse::from).toList();
    }

    @PutMapping("/floor-plans/{planId}/restoration")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void restorePlan(@PathVariable UUID planId) {
        plans.restorePlan(planId);
    }

    @PostMapping("/floor-plans/{planId}/cameras")
    public ResponseEntity<CreatedCameraPositionResponse> createCamera(@PathVariable UUID planId,
            @Valid @RequestBody CameraController.CameraRequest request) {
        var created = plans.createCamera(planId, request.technicalReference(), request.status());
        Position position = created.position();
        return ResponseEntity.status(HttpStatus.CREATED)
                .cacheControl(CacheControl.noStore())
                .body(new CreatedCameraPositionResponse(
                        position.targetId(), position.x(), position.y(), created.ingestionToken()));
    }

    @PostMapping(path = "/floor-plans", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<PlanResponse> createPlan(@Valid @ModelAttribute PlanUpload request) throws IOException {
        FloorPlan plan = plans.createPlan(request.name(), readImage(request.image()));
        return ResponseEntity.created(URI.create("/api/floor-plans/" + plan.id())).body(PlanResponse.from(plan));
    }

    @GetMapping("/floor-plans/{planId}")
    public PlanDetailsResponse plan(@PathVariable UUID planId) {
        PlanDetails details = plans.plan(planId);
        return new PlanDetailsResponse(PlanResponse.from(details.plan()),
                details.cameras().stream().map(PositionResponse::from).toList());
    }

    @GetMapping("/floor-plans/{planId}/image")
    public ResponseEntity<byte[]> image(@PathVariable UUID planId) {
        Image image = plans.image(planId);
        return ResponseEntity.ok().contentType(MediaType.parseMediaType(image.contentType())).body(image.data());
    }

    @PutMapping("/floors/{floorId}/plan")
    public FloorResponse publish(@PathVariable UUID floorId, @Valid @RequestBody PublishRequest request) {
        return FloorResponse.from(plans.publish(
                floorId, request.planId(), Boolean.TRUE.equals(request.positionsReviewed())));
    }

    @PutMapping("/floors/{floorId}/plan/deactivation")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void disable(@PathVariable UUID floorId) {
        plans.disable(floorId);
    }

    @DeleteMapping("/floors/{floorId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteFloor(@PathVariable UUID floorId) {
        plans.deleteFloor(floorId);
    }

    @DeleteMapping("/floor-plans/{planId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void archivePlan(@PathVariable UUID planId) {
        plans.archivePlan(planId);
    }

    @PutMapping("/floor-plans/{planId}/cameras/{cameraId}")
    public PositionResponse saveCamera(@PathVariable UUID planId, @PathVariable UUID cameraId,
                                       @Valid @RequestBody Coordinates coordinates) {
        return PositionResponse.from(plans.savePosition(
                planId, new Position(cameraId, coordinates.x(), coordinates.y())));
    }

    @DeleteMapping("/floor-plans/{planId}/cameras/{cameraId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void removeCamera(@PathVariable UUID planId, @PathVariable UUID cameraId) {
        plans.removePosition(planId, cameraId);
    }

    private static Image readImage(MultipartFile file) throws IOException {
        if (file.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "An image is required");
        }
        if (file.getSize() > MAX_IMAGE_BYTES) {
            throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE, "The image exceeds 10 MB");
        }

        byte[] bytes = file.getBytes();
        try (var input = new MemoryCacheImageInputStream(new ByteArrayInputStream(bytes))) {
            Iterator<ImageReader> readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) {
                throw unsupportedImage();
            }
            ImageReader reader = readers.next();
            try {
                String type = switch (reader.getFormatName().toLowerCase(Locale.ROOT)) {
                    case "png" -> MediaType.IMAGE_PNG_VALUE;
                    case "jpeg" -> MediaType.IMAGE_JPEG_VALUE;
                    default -> throw unsupportedImage();
                };
                reader.setInput(input, true, true);
                long pixels = (long) reader.getWidth(0) * reader.getHeight(0);
                if (pixels > MAX_IMAGE_PIXELS) {
                    throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE, "The image exceeds 25 megapixels");
                }
                // The JPEG reader may return a partial image and report truncation as a warning.
                var decodeWarning = new AtomicBoolean();
                reader.addIIOReadWarningListener((source, warning) -> decodeWarning.set(true));
                reader.read(0).flush();
                if (decodeWarning.get()) {
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The image could not be decoded cleanly");
                }
                return new Image(type, bytes);
            } catch (IOException exception) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The image could not be decoded", exception);
            } finally {
                reader.dispose();
            }
        }
    }

    private static ResponseStatusException unsupportedImage() {
        return new ResponseStatusException(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "Only PNG and JPEG are supported");
    }

    public record FloorResponse(UUID id, String name, UUID planId, boolean enabled) {
        private static FloorResponse from(Floor floor) {
            return new FloorResponse(floor.id(), floor.name(), floor.planId(), floor.enabled());
        }
    }

    public record PlanResponse(UUID id, String name, UUID floorId, boolean enabled) {
        private static PlanResponse from(FloorPlan plan) {
            return new PlanResponse(plan.id(), plan.name(), plan.floorId(), plan.enabled());
        }
    }

    public record PositionResponse(UUID targetId, BigDecimal x, BigDecimal y) {
        private static PositionResponse from(Position position) {
            return new PositionResponse(position.targetId(), position.x(), position.y());
        }
    }

    public record CreatedCameraPositionResponse(UUID targetId, BigDecimal x, BigDecimal y, String ingestionToken) {
        @Override
        public String toString() {
            return "CreatedCameraPositionResponse[targetId=" + targetId + ", x=" + x + ", y=" + y + "]";
        }
    }

    public record PlanDetailsResponse(PlanResponse plan, List<PositionResponse> cameras) {}

    public record FloorRequest(@NotBlank @Size(max = 150) String name) {}
    public record PlanUpload(@NotBlank @Size(max = 150) String name, @NotNull MultipartFile image) {}
    public record PublishRequest(@NotNull UUID planId, Boolean positionsReviewed) {}
    public record Coordinates(@NotNull @DecimalMin("0") @DecimalMax("1") BigDecimal x,
                              @NotNull @DecimalMin("0") @DecimalMax("1") BigDecimal y) {}
}
