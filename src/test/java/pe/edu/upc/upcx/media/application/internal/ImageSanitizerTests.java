package pe.edu.upc.upcx.media.application.internal;

import static org.junit.jupiter.api.Assertions.*;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.zip.CRC32;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import pe.edu.upc.upcx.shared.domain.exceptions.DomainException;
import pe.edu.upc.upcx.testing.SyntheticImages;

class ImageSanitizerTests {
    @Test void jpegStripsPrivateMetadataAndTrailingPayloadButKeepsCameraOrientation() throws Exception {
        byte[] jpeg = SyntheticImages.encoded("jpeg");
        byte[] orientation = {'E','x','i','f',0,0,'M','M',0,42,0,0,0,8,0,1,1,18,0,3,0,0,0,1,0,6,0,0,0,0,0,0};
        var bytes = new ByteArrayOutputStream(); bytes.write(jpeg, 0, 2);
        bytes.writeBytes(segment(225, orientation));
        bytes.writeBytes(segment(226, "private GPS ICC data".getBytes(StandardCharsets.UTF_8)));
        bytes.writeBytes(segment(254, "private comment".getBytes(StandardCharsets.UTF_8)));
        bytes.write(jpeg, 2, jpeg.length-2); bytes.writeBytes("trailing executable".getBytes(StandardCharsets.UTF_8));
        var sanitized = JpegSanitizer.sanitize(bytes.toByteArray(), 1600);
        assertEquals(1, ImageIO.read(new java.io.ByteArrayInputStream(sanitized)).getWidth());
        String payload = new String(sanitized, StandardCharsets.ISO_8859_1);
        assertFalse(payload.contains("private")); assertFalse(payload.contains("trailing"));
        assertTrue(payload.contains("Exif"));
        assertArrayEquals(sanitized, JpegSanitizer.sanitize(sanitized, 1600));
        assertEquals((byte)217, sanitized[sanitized.length-1]);
    }

    @Test void jpegRetainsAdobeColorTransformAndRejectsCmykAndTruncation() throws Exception {
        byte[] jpeg = SyntheticImages.encoded("jpeg");
        byte[] adobe = {'A','d','o','b','e',0,100,0,0,0,0,1};
        var rgb = inject(jpeg, segment(238, adobe));
        assertTrue(new String(JpegSanitizer.sanitize(rgb, 0), StandardCharsets.ISO_8859_1).contains("Adobe"));
        adobe[11] = 2;
        assertThrows(DomainException.class, () -> JpegSanitizer.sanitize(inject(jpeg, segment(238, adobe)), 0));
        assertThrows(DomainException.class, () -> JpegSanitizer.sanitize(Arrays.copyOf(jpeg, jpeg.length-2), 0));
        byte[] forged = jpeg.clone();
        for (int i = 2; i < forged.length-10; i++) if (forged[i] == (byte)255 && forged[i+1] == (byte)192) { forged[i+9] = 4; break; }
        assertThrows(DomainException.class, () -> JpegSanitizer.sanitize(forged, 0));
    }

    @Test void jpegBoundsNewThumbnailsWhileAllowingLegacyLargeUploads() throws Exception {
        var bytes = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(481, 1, BufferedImage.TYPE_INT_RGB), "jpeg", bytes);
        var jpeg = bytes.toByteArray();
        assertDoesNotThrow(() -> JpegSanitizer.sanitize(jpeg, 0));
        assertEquals("image.too_large", assertThrows(DomainException.class, () -> JpegSanitizer.sanitize(jpeg, 480)).code());
    }

    @Test void pngStripsAncillaryChunksAndPayloadWithoutChangingCompressedPixels() throws Exception {
        byte[] png = SyntheticImages.encoded("png");
        var output = new ByteArrayOutputStream(); output.write(png, 0, 33);
        output.writeBytes(chunk("tEXt", "private location".getBytes(StandardCharsets.UTF_8)));
        output.write(png, 33, png.length-33); output.writeBytes(new byte[]{1,2,3,4});
        assertArrayEquals(png, PngSanitizer.sanitize(output.toByteArray(), 1600));
    }

    @Test void pngRejectsCorruptCrcAndTruncatedZlibEvenWithValidCrcs() throws Exception {
        byte[] png = SyntheticImages.encoded("png");
        byte[] corrupt = png.clone(); corrupt[40] ^= 1;
        assertThrows(DomainException.class, () -> PngSanitizer.sanitize(corrupt, 0));
        int length = ByteBuffer.wrap(png, 33, 4).getInt();
        var output = new ByteArrayOutputStream(); output.write(png, 0, 33);
        output.writeBytes(chunk("IDAT", Arrays.copyOfRange(png, 41, 41+length-1)));
        output.write(png, 45+length, png.length-45-length);
        assertThrows(DomainException.class, () -> PngSanitizer.sanitize(output.toByteArray(), 0));
    }

    @Test void pngRejectsForgedSmallDimensionsInsteadOfExpandingHiddenPixels() throws Exception {
        var encoded = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(10, 10, BufferedImage.TYPE_INT_RGB), "png", encoded);
        byte[] png = encoded.toByteArray();
        ByteBuffer.wrap(png).putInt(16, 1).putInt(20, 1);
        var crc = new CRC32(); crc.update(png, 12, 17); ByteBuffer.wrap(png).putInt(29, (int)crc.getValue());
        assertThrows(DomainException.class, () -> PngSanitizer.sanitize(png, 0));
    }

    private static byte[] segment(int marker, byte[] payload) {
        var out = new ByteArrayOutputStream(); out.write(255); out.write(marker);
        out.write((payload.length+2) >> 8); out.write((payload.length+2) & 255); out.writeBytes(payload);
        return out.toByteArray();
    }
    private static byte[] inject(byte[] jpeg, byte[] segment) {
        var out = new ByteArrayOutputStream(); out.write(jpeg, 0, 2); out.writeBytes(segment); out.write(jpeg, 2, jpeg.length-2); return out.toByteArray();
    }
    private static byte[] chunk(String type, byte[] payload) {
        var out = ByteBuffer.allocate(payload.length+12); out.putInt(payload.length); out.put(type.getBytes(StandardCharsets.US_ASCII)); out.put(payload);
        var crc = new CRC32(); crc.update(out.array(), 4, payload.length+4); out.putInt((int)crc.getValue()); return out.array();
    }
}
