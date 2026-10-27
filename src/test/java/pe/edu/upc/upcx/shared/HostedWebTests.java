package pe.edu.upc.upcx.shared;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.MockServletContext;
import org.springframework.core.env.MapPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;
import pe.edu.upc.upcx.shared.infrastructure.HostedWebConfiguration;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class HostedWebTests {
    @TempDir Path directory;

    @TestConfiguration
    @EnableWebMvc
    @Import(HostedWebConfiguration.class)
    static class WebOnly {}

    @Test
    void apiOnlyDeploymentDoesNotEnableHostedWeb() throws Exception {
        try (var context = new AnnotationConfigWebApplicationContext()) {
            context.setServletContext(new MockServletContext());
            context.register(WebOnly.class);
            context.refresh();
            MockMvcBuilders.webAppContextSetup(context).build().perform(get("/index.html"))
                .andExpect(status().isNotFound());
        }
    }

    @Test
    void servesSpaAndConfigWithoutHidingErrorsOrExposingFiles() throws Exception {
        Files.createDirectories(directory.resolve("assets"));
        Files.writeString(directory.resolve("index.html"), "<html>UPC-X compiled web</html>");
        Files.writeString(directory.resolve("config.json"), "{\"apiBase\":\"\"}");
        Files.writeString(directory.resolve("release.json"), "{\"api\":\"tested\"}");
        Files.writeString(directory.resolve("assets/app-123.js"), "compiled-js");
        Files.writeString(directory.resolve(".secret"), "must-not-be-served");
        try (var context = new AnnotationConfigWebApplicationContext()) {
            context.setServletContext(new MockServletContext());
            context.getEnvironment().getPropertySources().addFirst(
                new MapPropertySource("hosted-web-test", Map.of("upcx.web-dir", directory.toString())));
                context.register(WebOnly.class);
                context.refresh();
                MockMvc mvc = MockMvcBuilders.webAppContextSetup(context).build();
                mvc.perform(get("/")).andExpect(status().isOk()).andExpect(forwardedUrl("/index.html"));
                for (String route : new String[]{"/index.html", "/inicio", "/conversaciones/123/acuerdo"}) {
                    mvc.perform(get(route)).andExpect(status().isOk())
                        .andExpect(content().string("<html>UPC-X compiled web</html>"))
                        .andExpect(header().string("Cache-Control", "no-store"));
                }
                mvc.perform(get("/config.json")).andExpect(status().isOk())
                    .andExpect(content().json("{\"apiBase\":\"\"}"))
                    .andExpect(header().string("Cache-Control", "no-store"));
                mvc.perform(get("/release.json")).andExpect(header().string("Cache-Control", "no-store"));
                mvc.perform(get("/assets/app-123.js")).andExpect(status().isOk())
                    .andExpect(header().string("Cache-Control", "max-age=31536000, public, immutable"));
                for (String route : new String[]{"/api", "/api/not-found", "/actuator/not-found",
                        "/v3/not-found", "/assets/missing.js", "/missing.js", "/.secret"}) {
                    mvc.perform(get(route)).andExpect(status().isNotFound());
                }
                mvc.perform(post("/inicio")).andExpect(status().isMethodNotAllowed());
        }
    }
}
