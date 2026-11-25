package pe.edu.upc.upcx.media.interfaces.acl;

import java.io.InputStream;

/** Voice note bytes and the container type detected when they were uploaded. */
public record AudioContent(InputStream stream, long length, String contentType) {}
