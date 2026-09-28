package com.cloudtea.merchantworkflow;

import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class WorkflowDtos {
    private WorkflowDtos() {}
    public enum Channel { MINIPROGRAM, WECHAT_MOMENTS, SOCIAL_GENERIC }
    public enum Decision { APPROVE, REJECT }
    public enum Slot { HOME_HERO, HOME_NEW }
    public record CreateRun(@NotBlank @Pattern(regexp="PRODUCT_LAUNCH_V1") String templateKey,
                            @Min(1) @Max(1) int templateVersion, @NotNull ObjectNode draft) {}
    public record RevisionCommand(@Min(1) long expectedRevision) {}
    public record DraftCommand(@Min(1) long expectedRevision,@NotNull ObjectNode draft) {}
    public record CreativeCommand(@Min(1) long expectedRevision,@NotNull ObjectNode content) {}
    public record RetryCommand(@Min(1) long expectedRevision,@NotNull UUID stepId) {}
    public record CancelCommand(@Min(1) long expectedRevision,@Size(max=500) String reason) {}
    public record Publication(boolean siteEnabled,@NotNull @Size(max=2) List<@NotNull Slot> slots,
                              Instant startsAt,Instant endsAt,@Min(0) @Max(100) int priority) {}
    public record SubmitCommand(@Min(1) long expectedRevision,@NotNull @Size(max=3) List<@NotNull UUID> selectedCreativeIds,
                                @NotNull @Valid Publication publication) {}
    public record ReviewCommand(@Min(1) long expectedRevision,@NotNull UUID reviewId,
                                @NotBlank @Pattern(regexp="[0-9a-f]{64}") String snapshotHash,
                                @NotNull Decision decision,@Size(max=500) String reason) {}
}
