package pt.urbanfix.photos;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import pt.urbanfix.shared.PhotoContracts.UploadBatch;
import pt.urbanfix.shared.PhotoContracts.UploadedBatch;

@Service
class PhotoStore {
    private final JdbcClient database;
    private final ImageValidation images;

    PhotoStore(JdbcClient database, ImageValidation images) {
        this.database = database;
        this.images = images;
    }

    @Transactional
    UploadedBatch save(UploadBatch batch) {
        var fingerprint = fingerprint(batch.photos());
        int inserted = database.sql("""
                INSERT INTO photo_batch(id, fingerprint) VALUES (:id, :fingerprint) ON CONFLICT DO NOTHING
                """).param("id", batch.batchId()).param("fingerprint", fingerprint).update();
        if (inserted == 0) {
            var stored = database.sql("SELECT fingerprint FROM photo_batch WHERE id=:id FOR UPDATE")
                    .param("id", batch.batchId()).query(byte[].class).single();
            if (!Arrays.equals(stored, fingerprint)) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "The submission already has different photos.");
            }
            database.sql("UPDATE photo_batch SET touched_at=now() WHERE id=:id").param("id", batch.batchId()).update();
        } else {
            for (int index = 0; index < batch.photos().size(); index++) {
                var photo = images.validate(batch.photos().get(index));
                database.sql("""
                        INSERT INTO stored_photo(id, batch_id, position, mime_type, content, thumbnail)
                        VALUES (:id, :batch, :position, :mime, :content, :thumbnail)
                        """).param("id", UUID.randomUUID()).param("batch", batch.batchId()).param("position", index)
                        .param("mime", photo.mediaType()).param("content", photo.content())
                        .param("thumbnail", photo.thumbnail()).update();
            }
        }
        return new UploadedBatch(database.sql("SELECT id FROM stored_photo WHERE batch_id=:id ORDER BY position")
                .param("id", batch.batchId()).query(UUID.class).list());
    }

    StoredImage find(UUID id, boolean thumbnail) {
        return database.sql("SELECT mime_type, content, thumbnail FROM stored_photo WHERE id = :id")
                .param("id", id)
                .query((row, index) -> new StoredImage(thumbnail ? "image/png" : row.getString("mime_type"),
                        row.getBytes(thumbnail ? "thumbnail" : "content")))
                .optional().orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Photo not found."));
    }

    List<UUID> abandonedCandidates() {
        return database.sql("""
                SELECT id FROM photo_batch WHERE touched_at < now() - interval '24 hours'
                ORDER BY touched_at LIMIT 100
                """).query(UUID.class).list();
    }

    void reconcile(UUID id, boolean linked) {
        if (linked) {
            database.sql("UPDATE photo_batch SET touched_at=now() WHERE id=:id AND touched_at < now() - interval '24 hours'")
                    .param("id", id).update();
        } else {
            database.sql("DELETE FROM photo_batch WHERE id=:id AND touched_at < now() - interval '24 hours'")
                    .param("id", id).update();
        }
    }

    private static byte[] fingerprint(List<byte[]> photos) {
        try {
            var crypto = MessageDigest.getInstance("SHA-256");
            var batch = MessageDigest.getInstance("SHA-256");
            for (var photo : photos) {
                batch.update(crypto.digest(photo));
            }
            return batch.digest();
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    record StoredImage(String mediaType, byte[] bytes) {}
}
