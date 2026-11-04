package pe.edu.upc.upcx.media.application.internal;

import java.io.ByteArrayOutputStream;
import java.util.Arrays;
import pe.edu.upc.upcx.shared.domain.exceptions.DomainException;

/** Copies JPEG coding segments without decoding pixels. Camera metadata never leaves the upload. */
public final class JpegSanitizer {
    private JpegSanitizer() {}

    public static byte[] sanitize(byte[] input, int maxSide) {
        require(input.length >= 4 && u(input, 0) == 255 && u(input, 1) == 216);
        var output = new ByteArrayOutputStream(input.length);
        output.write(255); output.write(216);
        int position = 2, components = 0;
        boolean frame = false, scan = false;
        while (position < input.length) {
            require(u(input, position++) == 255);
            while (position < input.length && u(input, position) == 255) position++;
            require(position < input.length);
            int marker = u(input, position++);
            if (marker == 217) {
                require(frame && scan);
                output.write(255); output.write(217);
                return output.toByteArray(); // Never retain bytes appended after EOI.
            }
            require(marker != 0 && marker != 216 && (marker < 208 || marker > 215) && marker != 1);
            require(marker == 192 || marker == 193 || marker == 194 || marker == 196 || marker == 218
                || marker == 219 || marker == 221 || marker >= 224 && marker <= 239 || marker == 254);
            require(position + 2 <= input.length);
            int length = be16(input, position), start = position + 2, end = position + length;
            require(length >= 2 && end <= input.length);
            if (marker == 219) quantizationTables(input, start, end);
            if (marker == 196) huffmanTables(input, start, end);
            if (marker == 221) require(length == 4);
            if (marker >= 192 && marker <= 207 && marker != 196 && marker != 200 && marker != 204) {
                // Only baseline, extended sequential and progressive Huffman JPEGs are accepted.
                require(!frame && (marker == 192 || marker == 193 || marker == 194) && length >= 11);
                require(u(input, start) == 8);
                dimensions(be16(input, start + 3), be16(input, start + 1), maxSide);
                components = u(input, start + 5);
                require((components == 1 || components == 3) && length == 8 + 3 * components);
                for (int component = 0; component < components; component++) {
                    int sampling = u(input, start + 7 + component*3);
                    require((sampling >> 4) >= 1 && (sampling >> 4) <= 4 && (sampling & 15) >= 1 && (sampling & 15) <= 4
                        && u(input, start + 8 + component*3) <= 3);
                    for (int previous = 0; previous < component; previous++)
                        require(u(input, start + 6 + previous*3) != u(input, start + 6 + component*3));
                }
                frame = true;
            }
            if (marker == 238) {
                // Adobe APP14 defines the color transform. Preserve it, but reject CMYK/YCCK.
                require(length == 14 && Arrays.equals(Arrays.copyOfRange(input, start, start + 5), new byte[]{65,100,111,98,101}));
                require(u(input, end - 1) <= 1);
            }
            if (marker == 225) {
                int orientation = orientation(input, start, end);
                if (orientation > 1) writeOrientation(output, orientation);
            }
            if (marker < 224 || marker > 239 || marker == 238) {
                if (marker != 254) {
                    output.write(255); output.write(marker); output.write(input, position, length);
                }
            }
            position = end;
            if (marker == 218) {
                require(frame && length >= 8);
                int count = u(input, start);
                require(count >= 1 && count <= components && length == 6 + 2 * count);
                scan = true;
                int dataStart = position;
                while (position < input.length) {
                    if (u(input, position) != 255) { position++; continue; }
                    require(position + 1 < input.length);
                    int next = position + 1;
                    while (next < input.length && u(input, next) == 255) next++;
                    require(next < input.length);
                    int code = u(input, next);
                    if (code == 0 || code >= 208 && code <= 215) { position = next + 1; continue; }
                    break;
                }
                require(position > dataStart && position < input.length);
                output.write(input, dataStart, position - dataStart);
            }
        }
        throw invalid();
    }

    static void dimensions(int width, int height, int maxSide) {
        if (width <= 0 || height <= 0 || (long) width * height > 20_000_000 || maxSide > 0 && Math.max(width, height) > maxSide)
            throw DomainException.invalid("image.too_large");
    }

    private static void quantizationTables(byte[] input, int start, int end) {
        require(start < end);
        while (start < end) {
            int table = u(input, start++), precision = table >> 4;
            require(precision <= 1 && (table & 15) <= 3);
            int bytes = precision == 0 ? 64 : 128;
            require(bytes <= end - start);
            for (int i = 0; i < bytes; i += precision + 1)
                require(precision == 0 ? u(input, start+i) != 0 : be16(input, start+i) != 0);
            start += bytes;
        }
    }

    private static void huffmanTables(byte[] input, int start, int end) {
        require(start < end);
        while (start < end) {
            int table = u(input, start++);
            require((table >> 4) <= 1 && (table & 15) <= 3 && end - start >= 16);
            int values = 0, space = 1;
            for (int i = 0; i < 16; i++) {
                int count = u(input, start+i); values += count; space = space*2 - count;
                require(space >= 0);
            }
            start += 16;
            require(space > 0 && values > 0 && values <= 256 && values <= end - start);
            start += values;
        }
    }

    private static int orientation(byte[] input, int start, int end) {
        if (end - start < 14 || input[start] != 'E' || input[start+1] != 'x' || input[start+2] != 'i' || input[start+3] != 'f'
            || input[start+4] != 0 || input[start+5] != 0) return 1;
        int tiff = start + 6;
        boolean little = input[tiff] == 'I' && input[tiff+1] == 'I';
        if (!little && !(input[tiff] == 'M' && input[tiff+1] == 'M')) return 1;
        if (integer(input, tiff+2, 2, little) != 42) return 1;
        long offset = integer(input, tiff+4, 4, little);
        if (offset < 8 || offset > end - tiff - 2) return 1;
        int directory = tiff + (int)offset;
        int entries = (int)integer(input, directory, 2, little);
        if (entries > (end - directory - 2) / 12) return 1;
        for (int i = 0; i < entries; i++) {
            int entry = directory + 2 + 12*i;
            if (integer(input, entry, 2, little) == 274 && integer(input, entry+2, 2, little) == 3
                && integer(input, entry+4, 4, little) == 1) {
                int value = (int)integer(input, entry+8, 2, little);
                return value >= 1 && value <= 8 ? value : 1;
            }
        }
        return 1;
    }

    private static void writeOrientation(ByteArrayOutputStream output, int orientation) {
        byte[] exif = { (byte)255, (byte)225, 0, 34, 'E','x','i','f',0,0,'M','M',0,42,0,0,0,8,
            0,1,1,18,0,3,0,0,0,1,0,(byte)orientation,0,0,0,0,0,0 };
        output.writeBytes(exif);
    }

    private static long integer(byte[] b, int offset, int length, boolean little) {
        long result = 0;
        for (int i = 0; i < length; i++) result = (result << 8) | u(b, offset + (little ? length - i - 1 : i));
        return result;
    }
    private static int be16(byte[] b, int offset) { return u(b, offset) << 8 | u(b, offset+1); }
    private static int u(byte[] b, int offset) { return b[offset] & 255; }
    static void require(boolean valid) { if (!valid) throw invalid(); }
    static DomainException invalid() { return DomainException.invalid("image.format_invalid"); }
}
