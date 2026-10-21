package pe.edu.upc.upcx.iam.interfaces.rest;

import jakarta.servlet.http.HttpServletRequest;

/** The web keeps its session in an HttpOnly cookie; the mobile app sends it as a bearer token. */
public final class SessionCredentials {
    public static final String COOKIE = "upcx_session";

    private SessionCredentials() {}

    public static String token(HttpServletRequest req) {
        var header = req.getHeader("Authorization");
        if (header != null && header.startsWith("Bearer ")) return header.substring(7);
        if (req.getCookies() != null) for (var cookie : req.getCookies()) if (cookie.getName().equals(COOKIE)) return cookie.getValue();
        return "";
    }
}
