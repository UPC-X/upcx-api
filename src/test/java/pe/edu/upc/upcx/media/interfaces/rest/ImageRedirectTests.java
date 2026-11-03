package pe.edu.upc.upcx.media.interfaces.rest;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.net.URI;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import pe.edu.upc.upcx.iam.interfaces.acl.IamContextFacade;
import pe.edu.upc.upcx.media.application.internal.ImageService;
import pe.edu.upc.upcx.media.infrastructure.persistence.jdbc.ImageRepository;
import pe.edu.upc.upcx.media.infrastructure.storage.LocalMediaStorage;

class ImageRedirectTests {
    @TempDir java.nio.file.Path directory;

    @Test void aPublicMediaOriginRedirectsBothVariantsWithoutReadingTheDatabase() throws Exception {
        var storage = new LocalMediaStorage(directory.toString()) {
            @Override public Optional<URI> publicUrl(String key) { return Optional.of(URI.create("https://media.example.test/" + key)); }
        };
        var database = mock(ImageRepository.class);
        var mvc = MockMvcBuilders.standaloneSetup(new ImageController(mock(IamContextFacade.class), new ImageService(database, storage))).build();
        var id = UUID.randomUUID();
        mvc.perform(get("/api/images/" + id))
            .andExpect(status().isFound())
            .andExpect(header().string("Location", "https://media.example.test/listing/" + id + "/full"))
            .andExpect(header().string("Cache-Control", "public, max-age=86400"));
        mvc.perform(get("/api/images/" + id).param("variant", "thumb"))
            .andExpect(status().isFound())
            .andExpect(header().string("Location", "https://media.example.test/listing/" + id + "/thumb"));
        verifyNoInteractions(database);
    }
}
