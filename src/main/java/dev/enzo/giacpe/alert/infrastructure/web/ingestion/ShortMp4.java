package dev.enzo.giacpe.alert.infrastructure.web.ingestion;

import java.nio.ByteBuffer;
import java.util.function.Predicate;

final class ShortMp4 {

    static final int MAX_BYTES = 8 * 1024 * 1024;
    private static final long MAX_SECONDS = 15;

    private ShortMp4() {}

    static boolean valid(byte[] bytes) {
        var file = ByteBuffer.wrap(bytes);
        var first = next(file);
        if (first == null || first.type() != code("ftyp") || first.data().remaining() < 8) {
            return false;
        }
        Box movie = null;
        boolean hasMedia = false;
        while (file.hasRemaining()) {
            var box = next(file);
            if (box == null || box.type() == code("moof")) {
                return false;
            }
            if (box.type() == code("moov")) {
                if (movie != null) {
                    return false;
                }
                movie = box;
            }
            if (box.type() == code("mdat") && box.data().hasRemaining()) {
                hasMedia = true;
            }
        }
        if (movie == null || !hasMedia || has(movie, "mvex", box -> true)) {
            return false;
        }
        return has(movie, "mvhd", ShortMp4::shortDuration)
                && has(movie, "trak", track -> has(track, "mdia",
                media -> has(media, "hdlr", ShortMp4::videoHandler)));
    }

    private static boolean shortDuration(Box header) {
        var data = header.data();
        if (!data.hasRemaining()) {
            return false;
        }
        int version = data.get(0);
        if (version == 0 && data.remaining() >= 20) {
            return shortDuration(Integer.toUnsignedLong(data.getInt(12)), Integer.toUnsignedLong(data.getInt(16)));
        }
        if (version == 1 && data.remaining() >= 32) {
            return shortDuration(Integer.toUnsignedLong(data.getInt(20)), data.getLong(24));
        }
        return false;
    }

    private static boolean shortDuration(long unitsPerSecond, long duration) {
        return unitsPerSecond > 0 && duration > 0 && duration <= unitsPerSecond * MAX_SECONDS;
    }

    private static boolean videoHandler(Box handler) {
        return handler.data().remaining() >= 12 && handler.data().getInt(8) == code("vide");
    }

    private static boolean has(Box parent, String type, Predicate<Box> matches) {
        var contents = parent.data().duplicate();
        boolean found = false;
        while (contents.hasRemaining()) {
            var box = next(contents);
            if (box == null) {
                return false;
            }
            found |= box.type() == code(type) && matches.test(box);
        }
        return found;
    }

    private static Box next(ByteBuffer input) {
        int start = input.position();
        if (input.remaining() < 8) {
            return null;
        }
        long size = Integer.toUnsignedLong(input.getInt());
        int type = input.getInt();
        if (size == 1) {
            if (input.remaining() < Long.BYTES) {
                return null;
            }
            size = input.getLong();
        } else if (size == 0) {
            size = input.limit() - start;
        }
        if (size < input.position() - start || size > input.limit() - start) {
            return null;
        }
        int end = start + (int) size;
        var data = input.slice(input.position(), end - input.position());
        input.position(end);
        return new Box(type, data);
    }

    private static int code(String value) {
        return (value.charAt(0) << 24) | (value.charAt(1) << 16) | (value.charAt(2) << 8) | value.charAt(3);
    }

    private record Box(int type, ByteBuffer data) {}
}
