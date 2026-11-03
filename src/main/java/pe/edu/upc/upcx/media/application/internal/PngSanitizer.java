package pe.edu.upc.upcx.media.application.internal;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.zip.CRC32;
import java.util.zip.DataFormatException;
import java.util.zip.Inflater;

/** Validates PNG structure, CRCs and the bounded zlib stream, retaining only pixels and decoding data. */
public final class PngSanitizer {
    private static final byte[] SIGNATURE = {(byte)137,80,78,71,13,10,26,10};
    private PngSanitizer() {}

    public static byte[] sanitize(byte[] input, int maxSide) {
        JpegSanitizer.require(input.length >= 33 && Arrays.equals(Arrays.copyOf(input, 8), SIGNATURE));
        var output = new ByteArrayOutputStream(input.length); output.writeBytes(SIGNATURE);
        var pixels = new ByteArrayOutputStream();
        int position = 8, width = 0, height = 0, bits = 0, channels = 0, color = -1;
        boolean header = false, palette = false, data = false, dataEnded = false;
        while (position + 12 <= input.length) {
            int length = ByteBuffer.wrap(input, position, 4).getInt();
            JpegSanitizer.require(length >= 0 && length <= input.length - position - 12);
            String type = new String(input, position + 4, 4, StandardCharsets.US_ASCII);
            for (int i = position+4; i < position+8; i++) JpegSanitizer.require(input[i] >= 'A' && input[i] <= 'Z' || input[i] >= 'a' && input[i] <= 'z');
            JpegSanitizer.require(input[position+6] >= 'A' && input[position+6] <= 'Z');
            var crc = new CRC32(); crc.update(input, position+4, length+4);
            JpegSanitizer.require((int)crc.getValue() == ByteBuffer.wrap(input, position+8+length, 4).getInt());
            int start = position+8;
            if (!header) JpegSanitizer.require(type.equals("IHDR"));
            switch (type) {
                case "IHDR" -> {
                    JpegSanitizer.require(!header && length == 13);
                    var dimensions = ByteBuffer.wrap(input, start, 8); width = dimensions.getInt(); height = dimensions.getInt();
                    JpegSanitizer.dimensions(width, height, maxSide);
                    bits = input[start+8] & 255; color = input[start+9] & 255;
                    channels = switch (color) { case 0,3 -> 1; case 2 -> 3; case 4 -> 2; case 6 -> 4; default -> 0; };
                    JpegSanitizer.require(channels > 0 && (bits == 8 || bits == 16 && color != 3 || (bits == 1 || bits == 2 || bits == 4) && (color == 0 || color == 3)));
                    // Interlaced legacy PNGs are accepted below with Adam7's exact inflated length.
                    JpegSanitizer.require(input[start+10] == 0 && input[start+11] == 0 && (input[start+12] == 0 || input[start+12] == 1));
                    header = true;
                }
                case "PLTE" -> { JpegSanitizer.require(!palette && !data && length > 0 && length <= 768 && length % 3 == 0 && color != 0 && color != 4); palette = true; }
                case "tRNS" -> JpegSanitizer.require(!data && (color == 0 && length == 2 || color == 2 && length == 6 || color == 3 && palette && length > 0 && length <= 256));
                case "IDAT" -> { JpegSanitizer.require(!dataEnded && (color != 3 || palette)); pixels.write(input, start, length); data = true; }
                case "IEND" -> {
                    JpegSanitizer.require(length == 0 && data);
                    validatePixels(pixels.toByteArray(), width, height, bits * channels, input[28] == 1);
                    output.write(input, position, 12);
                    return output.toByteArray();
                }
                default -> JpegSanitizer.require(Character.isLowerCase(type.charAt(0))); // Unknown critical chunks change decoding.
            }
            if (data && !type.equals("IDAT")) dataEnded = true;
            if (type.equals("IHDR") || type.equals("PLTE") || type.equals("tRNS") || type.equals("IDAT")) output.write(input, position, length+12);
            position += length + 12;
        }
        throw JpegSanitizer.invalid();
    }

    private static void validatePixels(byte[] bytes, int width, int height, int pixelBits, boolean interlaced) {
        int[] xs = interlaced ? new int[]{0,4,0,2,0,1,0} : new int[]{0};
        int[] ys = interlaced ? new int[]{0,0,4,0,2,0,1} : new int[]{0};
        int[] dx = interlaced ? new int[]{8,8,4,4,2,2,1} : new int[]{1};
        int[] dy = interlaced ? new int[]{8,8,8,4,4,2,2} : new int[]{1};
        var inflater = new Inflater(); inflater.setInput(bytes);
        var buffer = new byte[8192];
        try {
            for (int pass = 0; pass < xs.length; pass++) {
                int columns = Math.max(0, (width - xs[pass] + dx[pass]-1) / dx[pass]);
                int rows = Math.max(0, (height - ys[pass] + dy[pass]-1) / dy[pass]);
                if (columns == 0 || rows == 0) continue;
                long stride = ((long)columns * pixelBits + 7) / 8 + 1;
                long expected = stride * rows, total = 0;
                while (total < expected) {
                    int count = inflater.inflate(buffer, 0, (int)Math.min(buffer.length, expected-total));
                    JpegSanitizer.require(count > 0);
                    for (int i = 0; i < count; i++) if ((total+i) % stride == 0) JpegSanitizer.require((buffer[i] & 255) <= 4);
                    total += count;
                }
            }
            JpegSanitizer.require(inflater.inflate(buffer, 0, 1) == 0 && inflater.finished() && inflater.getRemaining() == 0);
        } catch (DataFormatException e) { throw JpegSanitizer.invalid(); }
        finally { inflater.end(); }
    }
}
