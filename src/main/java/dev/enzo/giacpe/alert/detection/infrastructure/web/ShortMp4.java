package dev.enzo.giacpe.alert.detection.infrastructure.web;

import java.nio.ByteBuffer;
import java.util.NavigableMap;
import java.util.TreeMap;
import java.util.function.IntToLongFunction;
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
        NavigableMap<Long, Integer> mediaEnds = new TreeMap<>();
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
                mediaEnds.put((long) file.position() - box.data().remaining(), file.position());
            }
        }
        if (movie == null || mediaEnds.isEmpty() || has(movie, "mvex", box -> true)) {
            return false;
        }
        return has(movie, "mvhd", ShortMp4::shortDuration)
                && validVideoTracks(movie, mediaEnds, bytes.length);
    }

    private static boolean validVideoTracks(Box movie, NavigableMap<Long, Integer> mediaEnds, int fileSize) {
        var contents = movie.data().duplicate();
        boolean video = false;
        while (contents.hasRemaining()) {
            var track = next(contents);
            if (track == null) {
                return false;
            }
            if (track.type() != code("trak")) {
                continue;
            }
            var media = uniqueChild(track, "mdia");
            var handler = uniqueChild(media, "hdlr");
            if (handler == null || handler.data().remaining() < 12) {
                return false;
            }
            if (handler.data().getInt(8) == code("vide")) {
                video = true;
                var table = uniqueChild(uniqueChild(media, "minf"), "stbl");
                if (!validSamples(table, mediaEnds, fileSize)) {
                    return false;
                }
            }
        }
        return video;
    }

    private static boolean validSamples(Box table, NavigableMap<Long, Integer> mediaEnds, int fileSize) {
        var mapping = entries(uniqueChild(table, "stsc"), 12);
        var offsets = entries(uniqueChild(table, "stco", "co64"), 0);
        var sizes = sampleSizes(uniqueChild(table, "stsz", "stz2"), fileSize);
        if (mapping == null || offsets == null || sizes == null) {
            return false;
        }

        int runCount = mapping.data().getInt(4);
        int chunkCount = offsets.data().getInt(4);
        int offsetWidth = offsets.type() == code("stco") ? 4 : 8;
        if (runCount == 0 || chunkCount == 0 || mapping.data().getInt(8) != 1) {
            return false;
        }
        int previousFirstChunk = 0;
        for (int run = 0; run < runCount; run++) {
            int index = 8 + run * 12;
            int firstChunk = mapping.data().getInt(index);
            if (firstChunk <= previousFirstChunk || firstChunk > chunkCount
                    || unsignedInt(mapping.data(), index + 4) == 0 || unsignedInt(mapping.data(), index + 8) == 0) {
                return false;
            }
            previousFirstChunk = firstChunk;
        }

        int sample = 0;
        int runIndex = 8;
        for (int chunk = 1; chunk <= chunkCount; chunk++) {
            if (runIndex + 12 < mapping.data().limit() && mapping.data().getInt(runIndex + 12) == chunk) {
                runIndex += 12;
            }
            long count = unsignedInt(mapping.data(), runIndex + 4);
            if (count > sizes.count() - sample) {
                return false;
            }
            int offsetIndex = 8 + (chunk - 1) * offsetWidth;
            long offset = offsetWidth == 4 ? unsignedInt(offsets.data(), offsetIndex)
                    : offsets.data().getLong(offsetIndex);
            var media = mediaEnds.floorEntry(offset);
            if (media == null || offset >= media.getValue()) {
                return false;
            }
            long available = media.getValue() - offset;
            for (int i = 0; i < count; i++) {
                long size = sizes.sizeAt().applyAsLong(sample++);
                if (size == 0 || size > available) {
                    return false;
                }
                available -= size;
            }
        }
        return sample == sizes.count();
    }

    private static Box entries(Box box, int width) {
        if (box == null || box.data().remaining() < 8 || box.data().getInt(0) != 0) {
            return null;
        }
        int entryWidth = width == 0 ? (box.type() == code("stco") ? 4 : 8) : width;
        return 8 + unsignedInt(box.data(), 4) * entryWidth == box.data().remaining() ? box : null;
    }

    private static SampleSizes sampleSizes(Box box, int fileSize) {
        if (box == null || box.data().remaining() < 12 || box.data().getInt(0) != 0) {
            return null;
        }
        var data = box.data();
        long count = unsignedInt(data, 8);
        if (count == 0 || count > fileSize) {
            return null;
        }
        if (box.type() == code("stsz")) {
            long fixedSize = unsignedInt(data, 4);
            long entries = fixedSize == 0 ? count : 0;
            return data.remaining() == 12 + entries * 4
                    ? new SampleSizes((int) count, i -> fixedSize == 0 ? unsignedInt(data, 12 + i * 4) : fixedSize)
                    : null;
        }
        int bits = Byte.toUnsignedInt(data.get(7));
        if ((bits != 4 && bits != 8 && bits != 16) || data.remaining() != 12 + (count * bits + 7) / 8) {
            return null;
        }
        return new SampleSizes((int) count, i -> switch (bits) {
            case 4 -> (data.get(12 + i / 2) >>> (i % 2 == 0 ? 4 : 0)) & 15;
            case 8 -> Byte.toUnsignedInt(data.get(12 + i));
            default -> Short.toUnsignedInt(data.getShort(12 + i * 2));
        });
    }

    private static Box uniqueChild(Box parent, String... types) {
        if (parent == null) {
            return null;
        }
        var data = parent.data().duplicate();
        Box match = null;
        while (data.hasRemaining()) {
            var child = next(data);
            if (child == null) {
                return null;
            }
            for (String type : types) {
                if (child.type() == code(type)) {
                    if (match != null) {
                        return null;
                    }
                    match = child;
                }
            }
        }
        return match;
    }

    private static long unsignedInt(ByteBuffer data, int index) {
        return Integer.toUnsignedLong(data.getInt(index));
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

    private record SampleSizes(int count, IntToLongFunction sizeAt) {}
}
