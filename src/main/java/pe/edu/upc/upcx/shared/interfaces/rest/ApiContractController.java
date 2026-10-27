package pe.edu.upc.upcx.shared.interfaces.rest;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Properties;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class ApiContractController {
    /** Swagger UI ships as a webjar; its files are served under the version the build resolved. */
    public static final String SWAGGER_UI = "/webjars/swagger-ui/" + webjarVersion("swagger-ui") + "/";

    // The webjar's own index.html opens the Petstore sample, so this page names the contract. Requests stay disabled:
    // the first server listed is production, and calls belong to Bruno against the local API.
    private static final String DOCS_PAGE = """
        <!doctype html>
        <html lang="en">
        <head>
          <meta charset="utf-8">
          <meta name="viewport" content="width=device-width, initial-scale=1">
          <title>UPC-X API</title>
          <link rel="stylesheet" href="@ui@swagger-ui.css">
        </head>
        <body>
          <div id="swagger-ui"></div>
          <script src="@ui@swagger-ui-bundle.js"></script>
          <script>
            SwaggerUIBundle({ url: '/api/openapi.json', dom_id: '#swagger-ui', deepLinking: true, supportedSubmitMethods: [] });
          </script>
        </body>
        </html>
        """.replace("@ui@", SWAGGER_UI);

    @GetMapping(value="/api/openapi.json", produces=MediaType.APPLICATION_JSON_VALUE)
    Resource contract() { return new ClassPathResource("openapi.json"); }

    /** Browser view of the published contract. It does not replace the JSON or the Bruno collection. */
    @GetMapping(value="/api/docs", produces=MediaType.TEXT_HTML_VALUE)
    String docs() { return DOCS_PAGE; }

    private static String webjarVersion(String name) {
        var properties = new Properties();
        try (var in = new ClassPathResource("META-INF/maven/org.webjars/" + name + "/pom.properties").getInputStream()) {
            properties.load(in);
        } catch (IOException e) {
            throw new UncheckedIOException("The " + name + " webjar is missing", e);
        }
        return properties.getProperty("version");
    }
}
