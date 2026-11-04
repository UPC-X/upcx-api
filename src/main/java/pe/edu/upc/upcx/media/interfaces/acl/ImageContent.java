package pe.edu.upc.upcx.media.interfaces.acl;

import java.io.InputStream;

/** Sanitized image bytes and their detected content type, never the upload's declared type. */
public record ImageContent(InputStream stream, long length, String contentType) {
    public ImageContent(InputStream stream, long length) { this(stream, length, "image/png"); }
}
