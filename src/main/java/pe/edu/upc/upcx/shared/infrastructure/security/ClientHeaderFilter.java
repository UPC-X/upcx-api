package pe.edu.upc.upcx.shared.infrastructure.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Mutations must name the client. A required non-simple header plus exact-origin CORS blocks cross-site
 * form and script requests; authentication and participant checks stay in the application services.
 */
public class ClientHeaderFilter extends OncePerRequestFilter {
    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
        throws ServletException, IOException {
        if (!List.of("GET", "HEAD", "OPTIONS").contains(req.getMethod())
            && !List.of("web", "mobile").contains(String.valueOf(req.getHeader("X-UPCX-Client")))) {
            res.sendError(403); return;
        }
        chain.doFilter(req, res);
    }
}
