package pt.urbanfix.photos;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.List;
import java.util.UUID;

import javax.imageio.ImageIO;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.server.ResponseStatusException;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import pt.urbanfix.shared.PhotoContracts;
import pt.urbanfix.shared.PhotoContracts.UploadBatch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Testcontainers
@SpringBootTest(properties = {"eureka.client.enabled=false", "URBANFIX_INTERNAL_SECRET=integration-only-secret-32-characters"})
class PhotoStoreIntegrationTest {
    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17-alpine");

    @Autowired private PhotoStore store;
    @Autowired private JdbcClient database;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        properties.add("spring.datasource.username", POSTGRES::getUsername);
        properties.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @Test
    void validatesContentAndProducesAReusableThumbnail() throws IOException {
        UUID batch = UUID.randomUUID();
        var input = new UploadBatch(batch, List.of(png()));
        var original = store.save(input);
        assertThat(store.save(input)).isEqualTo(original);
        var thumbnail = store.find(original.photoIds().getFirst(), true);
        assertThat(thumbnail.mediaType()).isEqualTo("image/png");
        assertThat(ImageIO.read(new ByteArrayInputStream(thumbnail.bytes())).getWidth()).isEqualTo(420);
        assertThatThrownBy(() -> store.save(new UploadBatch(UUID.randomUUID(), List.of(new byte[] {1, 2, 3}))))
                .isInstanceOfSatisfying(ResponseStatusException.class, error ->
                        assertThat(error.getStatusCode().value()).isEqualTo(400));
        assertThatThrownBy(() -> store.save(new UploadBatch(UUID.randomUUID(),
                List.of(new byte[PhotoContracts.MAX_PHOTO_BYTES + 1])))).isInstanceOf(ResponseStatusException.class);
    }

    @Test
    void reconciliationPreservesReferencedFilesAndCleansExpiredOrphans() throws IOException {
        UUID linked = UUID.randomUUID();
        UUID orphan = UUID.randomUUID();
        var valid = png();
        var linkedPhoto = store.save(new UploadBatch(linked, List.of(valid))).photoIds().getFirst();
        var orphanPhoto = store.save(new UploadBatch(orphan, List.of(valid))).photoIds().getFirst();
        database.sql("UPDATE photo_batch SET touched_at=now()-interval '25 hours' WHERE id IN (:linked,:orphan)")
                .param("linked", linked).param("orphan", orphan).update();
        assertThat(store.abandonedCandidates()).contains(linked, orphan);
        store.reconcile(linked, true);
        store.reconcile(orphan, false);
        assertThat(store.find(linkedPhoto, false).bytes()).isNotEmpty();
        assertThatThrownBy(() -> store.find(orphanPhoto, false)).isInstanceOfSatisfying(ResponseStatusException.class,
                error -> assertThat(error.getStatusCode().value()).isEqualTo(404));
    }

    private static byte[] png() throws IOException {
        var pixels = new BufferedImage(800, 400, BufferedImage.TYPE_INT_RGB);
        try (var output = new ByteArrayOutputStream()) {
            ImageIO.write(pixels, "png", output);
            return output.toByteArray();
        }
    }
}
