package pe.edu.upc.upcx.media.interfaces.acl;

import java.io.InputStream;

/** A stored image as other contexts receive it: the normalized PNG and its length in bytes. */
public record ImageContent(InputStream stream, long length) {}
