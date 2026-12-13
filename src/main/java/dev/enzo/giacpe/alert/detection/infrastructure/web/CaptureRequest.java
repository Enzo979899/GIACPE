package dev.enzo.giacpe.alert.detection.infrastructure.web;

import dev.enzo.giacpe.alert.detection.ingestion.application.port.DetectionIngestion.Capture;
import dev.enzo.giacpe.alert.evidence.domain.model.DetectionEvidence.Failure;
import tools.jackson.databind.JsonNode;

import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.Base64;

final class CaptureRequest {

    static final int MAX_BYTES = 2 * 1024 * 1024;
    private static final int MAX_BASE64_LENGTH = ((MAX_BYTES + 2) / 3) * 4;
    private static final long MAX_PIXELS = 12_000_000;

    private CaptureRequest() {}

    static Capture parse(JsonNode capture) {
        if (capture == null || capture.isNull()) {
            return null;
        }
        if (!capture.isObject()) {
            return new Capture.Failed(Failure.INVALID_IMAGE);
        }
        if (capture.has("failure")) {
            if (capture.has("mediaType") || capture.has("contentBase64")) {
                return new Capture.Failed(Failure.INVALID_IMAGE);
            }
            return switch (text(capture, "failure")) {
                case "GENERATION_FAILED" -> new Capture.Failed(Failure.GENERATION_FAILED);
                case "DELIVERY_FAILED" -> new Capture.Failed(Failure.DELIVERY_FAILED);
                default -> new Capture.Failed(Failure.INVALID_IMAGE);
            };
        }

        String mediaType = text(capture, "mediaType");
        String encoded = text(capture, "contentBase64");
        if (encoded.isEmpty() || encoded.length() > MAX_BASE64_LENGTH) {
            return new Capture.Failed(Failure.INVALID_IMAGE);
        }
        try {
            byte[] bytes = Base64.getDecoder().decode(encoded);
            if (validImage(mediaType, bytes)) {
                return new Capture.Image(mediaType, bytes);
            }
        } catch (IllegalArgumentException failure) {
            return new Capture.Failed(Failure.INVALID_IMAGE);
        }
        return new Capture.Failed(Failure.INVALID_IMAGE);
    }

    static boolean validImage(String mediaType, byte[] bytes) {
        String format = switch (mediaType) {
            case "image/jpeg" -> "JPEG";
            case "image/png" -> "PNG";
            default -> "";
        };
        try {
            return !format.isEmpty() && bytes.length <= MAX_BYTES && isValidImage(bytes, format);
        } catch (IOException | RuntimeException failure) {
            return false;
        }
    }

    private static boolean isValidImage(byte[] bytes, String format) throws IOException {
        try (var input = new MemoryCacheImageInputStream(new ByteArrayInputStream(bytes))) {
            var readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) {
                return false;
            }
            var reader = readers.next();
            try {
                reader.setInput(input, true, true);
                return format.equalsIgnoreCase(reader.getFormatName())
                        && (long) reader.getWidth(0) * reader.getHeight(0) <= MAX_PIXELS
                        && reader.read(0) != null;
            } finally {
                reader.dispose();
            }
        }
    }

    private static String text(JsonNode capture, String field) {
        JsonNode value = capture.get(field);
        return value != null && value.isTextual() ? value.asText() : "";
    }
}
