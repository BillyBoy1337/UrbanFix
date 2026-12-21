package pt.urbanfix.shared;

import java.util.List;
import java.util.UUID;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public final class PhotoContracts {
    public static final int MAX_PHOTO_BYTES = 5 * 1024 * 1024;
    public static final String INTERNAL_HEADER = "X-UrbanFix-Internal";

    private PhotoContracts() {}

    public record UploadBatch(@NotNull UUID batchId, @NotNull @Size(min = 1, max = 3) List<@NotNull byte[]> photos) {}
    public record UploadedBatch(List<UUID> photoIds) {}
}
