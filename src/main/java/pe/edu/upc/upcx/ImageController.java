package pe.edu.upc.upcx;

import jakarta.servlet.http.HttpServletRequest;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import javax.imageio.ImageIO;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.*;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/images")
class ImageController {
    private final AuthService auth; private final JdbcClient db; private final Path root;
    ImageController(AuthService auth, JdbcClient db, @Value("${upcx.upload-dir}") String root) throws IOException {
        this.auth=auth;this.db=db;this.root=Path.of(root).toAbsolutePath();Files.createDirectories(this.root);
    }
    @PostMapping(consumes=MediaType.MULTIPART_FORM_DATA_VALUE)
    Object upload(HttpServletRequest req, @RequestParam("file") MultipartFile file) throws IOException {
        var user=auth.current(req).id();
        if (file.isEmpty() || file.getSize()>5*1024*1024) throw ApiErrors.bad("La imagen debe pesar hasta 5 MB.");
        try (var stream = ImageIO.createImageInputStream(file.getInputStream())) {
            var readers=ImageIO.getImageReaders(stream);
            if (!readers.hasNext()) throw ApiErrors.bad("Usa una imagen JPEG o PNG válida.");
            var reader=readers.next();
            try {
                reader.setInput(stream);
                if (!List.of("JPEG","PNG").contains(reader.getFormatName().toUpperCase(Locale.ROOT))) throw ApiErrors.bad("Usa una imagen JPEG o PNG.");
                if ((long)reader.getWidth(0)*reader.getHeight(0)>20_000_000) throw ApiErrors.bad("La imagen supera 20 megapíxeles.");
                var image=reader.read(0);var id=UUID.randomUUID();
                // Re-encode to remove embedded metadata and non-image payloads.
                ImageIO.write(image,"png",root.resolve(id+".png").toFile());
                db.sql("INSERT INTO images(id,owner_id,content_type) VALUES (?,?,'image/png')").params(id,user).update();
                return Map.of("id",id,"url","/api/images/"+id);
            } finally { reader.dispose(); }
        }
    }
    @GetMapping("/{id}") ResponseEntity<byte[]> image(@PathVariable UUID id) throws IOException {
        var path=root.resolve(id+".png");
        if (!Files.exists(path)) return ResponseEntity.notFound().build();
        return ResponseEntity.ok().contentType(MediaType.IMAGE_PNG).header("Cache-Control","public, max-age=86400")
            .header("X-Content-Type-Options","nosniff").body(Files.readAllBytes(path));
    }
}
