package pe.edu.upc.upcx.shared.infrastructure;

import java.io.IOException;
import java.nio.file.Path;
import java.nio.file.Files;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import org.springframework.web.servlet.config.annotation.ViewControllerRegistry;
import org.springframework.web.servlet.resource.PathResourceResolver;

/** Optional compiled SPA. API-only deployments do not enable this configuration. */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "upcx.web-dir")
public final class HostedWebConfiguration implements WebMvcConfigurer {
    private final String location;

    public HostedWebConfiguration(@Value("${upcx.web-dir}") String directory) {
        Path root = Path.of(directory).toAbsolutePath().normalize();
        for (String required : new String[]{"index.html", "config.json", "release.json"}) {
            if (!Files.isRegularFile(root.resolve(required))) {
                throw new IllegalArgumentException("Configured hosted web directory is incomplete");
            }
        }
        String uri = root.toUri().toString();
        location = uri.endsWith("/") ? uri : uri + "/";
    }

    @Override
    public void addViewControllers(ViewControllerRegistry registry) {
        registry.addViewController("/").setViewName("forward:/index.html");
    }

    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        registry.addResourceHandler("/assets/**").addResourceLocations(location + "assets/")
            .setCacheControl(CacheControl.maxAge(Duration.ofDays(365)).cachePublic().immutable());
        registry.addResourceHandler("/**").addResourceLocations(location)
            .setCacheControl(CacheControl.noStore()).resourceChain(false)
            .addResolver(new SpaResolver());
    }

    private static final class SpaResolver extends PathResourceResolver {
        @Override
        protected Resource getResource(String path, Resource location) throws IOException {
            // Never turn API/health errors, missing assets, hidden files or traversal into HTML.
            if (path.startsWith("api/") || path.equals("api") || path.startsWith("actuator/")
                || path.equals("actuator") || path.startsWith("v3/") || path.startsWith("swagger-ui")
                || path.contains("..") || path.startsWith(".") || path.contains("/.")) return null;
            if (path.isEmpty()) return super.getResource("index.html", location);
            Resource resource = super.getResource(path, location);
            if (resource != null || path.contains(".")) return resource;
            return super.getResource("index.html", location);
        }
    }
}
