package pt.urbanfix.photos;

import java.util.UUID;

import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import pt.urbanfix.shared.InternalAccess;
import pt.urbanfix.shared.PhotoContracts.UploadBatch;
import pt.urbanfix.shared.PhotoContracts.UploadedBatch;

import static pt.urbanfix.shared.PhotoContracts.INTERNAL_HEADER;

@RestController
@RequestMapping("/internal/photos")
class PhotoController {
    private final PhotoStore store;
    private final InternalAccess internal;

    PhotoController(PhotoStore store, InternalAccess internal) {
        this.store = store;
        this.internal = internal;
    }

    @PostMapping("/batches")
    UploadedBatch upload(@RequestHeader(value = INTERNAL_HEADER, required = false) String credential,
                         @Valid @RequestBody UploadBatch batch) {
        internal.require(credential);
        return store.save(batch);
    }

    @GetMapping("/{id}")
    ResponseEntity<byte[]> photo(@RequestHeader(value = INTERNAL_HEADER, required = false) String credential,
                                 @PathVariable UUID id, @RequestParam(defaultValue = "false") boolean thumbnail) {
        internal.require(credential);
        var photo = store.find(id, thumbnail);
        return ResponseEntity.ok().contentType(MediaType.parseMediaType(photo.mediaType()))
                .header(HttpHeaders.CACHE_CONTROL, "private, no-store")
                .header("X-Content-Type-Options", "nosniff").body(photo.bytes());
    }
}
