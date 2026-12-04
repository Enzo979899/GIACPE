package dev.enzo.giacpe.facility.infrastructure.web;

import dev.enzo.giacpe.facility.application.FloorPlanService;
import dev.enzo.giacpe.facility.application.FloorPlanService.PlanDetails;
import dev.enzo.giacpe.facility.domain.model.FloorPlan;
import dev.enzo.giacpe.facility.domain.model.FloorPlan.Floor;
import dev.enzo.giacpe.facility.domain.model.FloorPlan.Image;
import dev.enzo.giacpe.facility.domain.model.FloorPlan.Position;
import dev.enzo.giacpe.facility.domain.model.FloorPlan.Target;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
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
    public List<Floor> floors() {
        return plans.floors();
    }

    @GetMapping("/floors/{floorId}")
    public Floor floor(@PathVariable UUID floorId) {
        return plans.floor(floorId);
    }

    @PostMapping("/floors")
    public ResponseEntity<Floor> createFloor(@Valid @RequestBody FloorRequest request) {
        Floor floor = plans.createFloor(request.name());
        return ResponseEntity.created(URI.create("/api/floors/" + floor.id())).body(floor);
    }

    @GetMapping("/floor-plans")
    public List<FloorPlan> listPlans() {
        return plans.plans();
    }

    @PostMapping(path = "/floor-plans", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<FloorPlan> createPlan(@Valid @ModelAttribute PlanUpload request) throws IOException {
        FloorPlan plan = plans.createPlan(request.name(), readImage(request.image()));
        return ResponseEntity.created(URI.create("/api/floor-plans/" + plan.id())).body(plan);
    }

    @GetMapping("/floor-plans/{planId}")
    public PlanDetails plan(@PathVariable UUID planId) {
        return plans.plan(planId);
    }

    @GetMapping("/floor-plans/{planId}/image")
    public ResponseEntity<byte[]> image(@PathVariable UUID planId) {
        Image image = plans.image(planId);
        return ResponseEntity.ok().contentType(MediaType.parseMediaType(image.contentType())).body(image.data());
    }

    @PutMapping("/floors/{floorId}/plan")
    public Floor publish(@PathVariable UUID floorId, @Valid @RequestBody PublishRequest request) {
        return plans.publish(floorId, request.planId(), Boolean.TRUE.equals(request.positionsReviewed()));
    }

    @PutMapping("/floors/{floorId}/plan/deactivation")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void disable(@PathVariable UUID floorId) {
        plans.disable(floorId);
    }

    @DeleteMapping("/floors/{floorId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void archiveFloor(@PathVariable UUID floorId) {
        plans.archiveFloor(floorId);
    }

    @DeleteMapping("/floor-plans/{planId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void archivePlan(@PathVariable UUID planId) {
        plans.archivePlan(planId);
    }

    @PutMapping("/floor-plans/{planId}/cameras/{cameraId}")
    public Position saveCamera(@PathVariable UUID planId, @PathVariable UUID cameraId,
                               @Valid @RequestBody Coordinates coordinates) {
        return plans.savePosition(planId, Target.CAMERA, new Position(cameraId, coordinates.x(), coordinates.y()));
    }

    @PutMapping("/floor-plans/{planId}/zones/{zoneId}")
    public Position saveZone(@PathVariable UUID planId, @PathVariable UUID zoneId,
                             @Valid @RequestBody Coordinates coordinates) {
        return plans.savePosition(planId, Target.ZONE, new Position(zoneId, coordinates.x(), coordinates.y()));
    }

    @DeleteMapping("/floor-plans/{planId}/cameras/{cameraId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void removeCamera(@PathVariable UUID planId, @PathVariable UUID cameraId) {
        plans.removePosition(planId, Target.CAMERA, cameraId);
    }

    @DeleteMapping("/floor-plans/{planId}/zones/{zoneId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void removeZone(@PathVariable UUID planId, @PathVariable UUID zoneId) {
        plans.removePosition(planId, Target.ZONE, zoneId);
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

    public record FloorRequest(@NotBlank @Size(max = 150) String name) {}
    public record PlanUpload(@NotBlank @Size(max = 150) String name, @NotNull MultipartFile image) {}
    public record PublishRequest(@NotNull UUID planId, Boolean positionsReviewed) {}
    public record Coordinates(@NotNull @DecimalMin("0") @DecimalMax("1") BigDecimal x,
                              @NotNull @DecimalMin("0") @DecimalMax("1") BigDecimal y) {}
}
