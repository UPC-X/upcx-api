package pe.edu.upc.upcx;

import jakarta.servlet.http.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseCookie;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/auth")
class AuthController {
    private final AuthService auth;
    private final boolean secure;
    AuthController(AuthService auth, @Value("${upcx.cookie-secure}") boolean secure) { this.auth = auth; this.secure = secure; }
    record Register(@NotBlank @Size(max=254) String email, @NotBlank @Size(max=80) String name, @NotBlank @Size(max=72) String password) {}
    record Credentials(@NotBlank @Size(max=254) String email, @NotBlank @Size(max=72) String password) {}
    record Address(@NotBlank @Size(max=254) String email) {}
    record Resend(@NotBlank @Size(max=254) String email, UUID challengeId) {}
    record Verify(@NotNull UUID challengeId, @NotBlank @Pattern(regexp="[0-9]{6}") String code) {}
    record Reset(@NotNull UUID challengeId, @NotBlank @Pattern(regexp="[0-9]{6}") String code, @NotBlank @Size(max=72) String password) {}
    @PostMapping("/register") Map<?,?> register(@Valid @RequestBody Register r) { return Map.of("challengeId", auth.register(r.email(), r.name(), r.password())); }
    @PostMapping("/resend") Map<?,?> resend(@Valid @RequestBody Resend r) { return Map.of("challengeId", auth.request(r.email(), "verify", r.challengeId())); }
    @PostMapping("/verify") Map<?,?> verify(@Valid @RequestBody Verify r) {
        var student = auth.verify(r.challengeId(),r.code(),"verify",null);
        return Map.of("message", auth.hasPassword(student) ? "Correo verificado. Ya puedes ingresar."
            : "Correo verificado. Crea tu contraseña desde «Olvidé mi contraseña» o entra con un código desde la app.");
    }
    @PostMapping("/forgot") Map<?,?> forgot(@Valid @RequestBody Address r) { return Map.of("challengeId", auth.request(r.email(), "reset")); }
    @PostMapping("/reset") Map<?,?> reset(@Valid @RequestBody Reset r) { auth.verify(r.challengeId(),r.code(),"reset",r.password()); return Map.of("message","Contraseña actualizada. Inicia sesión."); }
    @PostMapping("/login") Map<?,?> login(@Valid @RequestBody Credentials r, HttpServletRequest req, HttpServletResponse res) {
        return session(req, res, auth.login(r.email(), r.password()));
    }
    @PostMapping("/code") Map<?,?> code(@Valid @RequestBody Address r) { return Map.of("challengeId", auth.requestLoginCode(r.email())); }
    @PostMapping("/code/verify") Map<?,?> codeVerify(@Valid @RequestBody Verify r, HttpServletRequest req, HttpServletResponse res) {
        return session(req, res, auth.loginWithCode(r.challengeId(), r.code()));
    }
    Map<?,?> session(HttpServletRequest req, HttpServletResponse res, String token) {
        if ("mobile".equals(req.getHeader("X-UPCX-Client"))) return Map.of("token", token);
        res.addHeader("Set-Cookie", cookie(token, 43200));
        return Map.of("message", "Sesión iniciada");
    }
    @GetMapping("/me") Map<?,?> me(HttpServletRequest req) { return auth.profile(auth.current(req)); }
    @PostMapping("/logout") Map<?,?> logout(HttpServletRequest req, HttpServletResponse res) {
        auth.logout(req); res.addHeader("Set-Cookie",cookie("",0)); return Map.of("message","Sesión cerrada");
    }
    String cookie(String token, long age) { return ResponseCookie.from("upcx_session",token).httpOnly(true).secure(secure).sameSite("Lax").path("/api").maxAge(age).build().toString(); }
}
