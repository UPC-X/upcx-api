package pe.edu.upc.upcx.shared;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Properties;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.MessageSource;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import pe.edu.upc.upcx.shared.interfaces.rest.ApiContractController;

@SpringBootTest
class LocalizationTests {
    private static final Pattern KEY_LITERAL = Pattern.compile("\"([a-z]+(?:\\.[a-z_]+)+)\"");

    @Autowired WebApplicationContext context;
    @Autowired MessageSource messages;

    @Test
    void englishIsTheDefaultAndSpanishFollowsTheRequest() throws Exception {
        var mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        mvc.perform(get("/api/me/listings"))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.message").value("Sign in to continue."));
        mvc.perform(get("/api/me/listings").header("Accept-Language", "en-US"))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.message").value("Sign in to continue."));
        mvc.perform(get("/api/me/listings").header("Accept-Language", "es-419"))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.message").value("Inicia sesión para continuar."));
    }

    @Test
    void catalogLabelsFollowTheLanguageAndTheContractPagePointsAtTheJson() throws Exception {
        var mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        mvc.perform(get("/api/meta").header("Accept-Language", "en-US"))
            .andExpect(status().isOk())
            .andExpect(header().exists("X-Request-Id"))
            .andExpect(jsonPath("$.campuses[0]").value("Monterrico"))
            .andExpect(jsonPath("$.campus_options[?(@.value=='Tecnología')]").doesNotExist())
            .andExpect(jsonPath("$.category_options[?(@.value=='Tecnología')].label").value("Technology"));
        mvc.perform(get("/api/meta").header("Accept-Language", "es-419"))
            .andExpect(jsonPath("$.category_options[?(@.value=='Tecnología')].label").value("Tecnología"));
        mvc.perform(get("/api/docs")).andExpect(status().isFound()).andExpect(redirectedUrl(ApiContractController.SWAGGER_UI));
    }

    @Test
    void englishIsTheBaseBundleAndSpanishOverridesIt() {
        assertThat(messages.getMessage("auth.session_required", null, Locale.US)).isEqualTo("Sign in to continue.");
        assertThat(messages.getMessage("auth.session_required", null, Locale.forLanguageTag("es-419")))
            .isEqualTo("Inicia sesión para continuar.");
        assertThat(messages.getMessage("deal.campus_mismatch", null, Locale.US)).contains("listing's");
    }

    @Test
    void everyKeyTheCodeUsesIsDefinedInBothLanguagesAndNoneIsLeftOver() throws IOException {
        var english = keys("messages.properties");
        var spanish = keys("messages_es.properties");
        assertThat(spanish).isEqualTo(english);

        var prefixes = english.stream().map(key -> key.substring(0, key.indexOf('.'))).collect(Collectors.toSet());
        var used = new TreeSet<String>();
        try (var sources = Files.walk(Path.of("src/main/java"))) {
            for (var file : sources.filter(path -> path.toString().endsWith(".java")).toList()) {
                var matcher = KEY_LITERAL.matcher(Files.readString(file));
                while (matcher.find()) {
                    var literal = matcher.group(1);
                    if (prefixes.contains(literal.substring(0, literal.indexOf('.')))) used.add(literal);
                }
            }
        }
        assertThat(used).isEqualTo(english);
    }

    private static Set<String> keys(String bundle) throws IOException {
        var properties = new Properties();
        try (var input = LocalizationTests.class.getClassLoader().getResourceAsStream(bundle)) {
            properties.load(new InputStreamReader(input, StandardCharsets.UTF_8));
        }
        return new TreeSet<>(properties.stringPropertyNames());
    }
}
