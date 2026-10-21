package pe.edu.upc.upcx.testing;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import javax.imageio.ImageIO;

/** One-pixel images generated on the fly, so tests never ship or upload real photos. */
public final class SyntheticImages {
    private SyntheticImages() {}

    public static byte[] encoded(String format) throws IOException {
        var output = new ByteArrayOutputStream();
        if (!ImageIO.write(new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB), format, output))
            throw new IllegalStateException("No ImageIO writer for " + format);
        return output.toByteArray();
    }
}
