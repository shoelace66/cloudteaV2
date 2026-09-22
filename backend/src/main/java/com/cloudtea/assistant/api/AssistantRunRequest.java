package com.cloudtea.assistant.api;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import java.util.List;
import java.time.Instant;

public record AssistantRunRequest(
        @NotBlank @Pattern(regexp = "assistant-run-request\\.v1") String schemaVersion,
        @NotBlank String storeId,
        String conversationId,
        @NotNull Scene scene,
        @NotBlank String clientMessageId,
        @NotNull @Valid Input input,
        @Valid ExplicitDemand explicitDemand,
        @Valid BrewContext brewContext,
        @Valid InsightContext insightContext
) {
    public AssistantRunRequest(String schemaVersion,String storeId,String conversationId,Scene scene,String clientMessageId,Input input,ExplicitDemand explicitDemand,BrewContext brewContext){this(schemaVersion,storeId,conversationId,scene,clientMessageId,input,explicitDemand,brewContext,null);}
    public enum Scene { GUIDE, BREW_SUPPORT, MERCHANT_INSIGHT }
    public record Input(@Size(max = 2000) String text, @Size(max = 3) List<String> attachmentIds) {
        @AssertTrue(message = "文字与附件至少提供一项")
        public boolean hasContent() {
            return text != null && !text.isBlank() || attachmentIds != null && !attachmentIds.isEmpty();
        }
    }
    public record ExplicitDemand(
            @Min(0) @Max(10_000_000) Long budgetMaxFen,
            BudgetScope budgetScope,
            Purpose purpose,
            @Min(1) @Max(99) Integer quantity,
            @Size(max = 20) List<@Size(max = 40) String> preferredTeaTypes,
            @Size(max = 20) List<@Size(max = 40) String> avoidTags
    ) {}
    public enum BudgetScope { PER_ITEM, TOTAL }
    public enum Purpose { SELF, GIFT }
    public record BrewContext(String productId, String ownedTeaId, @Size(max = 50) String vessel,
                              @Min(20) @Max(5000) Integer waterMl,
                              @DecimalMin("0.1") @DecimalMax("100") Double teaGrams,
                              @Min(1) @Max(100) Integer waterTempC,
                              @Min(1) @Max(3600) Integer durationSeconds) {}
    public record InsightContext(@NotEmpty @Size(max=10) List<@NotBlank String> storeIds,
                                 @NotNull Instant windowStart,@NotNull Instant windowEnd,
                                 @NotBlank @Size(max=60) String timezone){
        @AssertTrue(message="经营分析时间范围必须有效且不超过 31 天") public boolean validWindow(){return windowStart==null||windowEnd==null||windowEnd.isAfter(windowStart)&&windowEnd.isBefore(windowStart.plusSeconds(31L*24*3600+1));}
    }
    @AssertTrue(message="场景参数不匹配")
    public boolean validScenePayload(){
        if(scene==null)return true;
        return switch(scene){
            case GUIDE -> brewContext==null&&insightContext==null;
            case BREW_SUPPORT -> insightContext==null;
            case MERCHANT_INSIGHT -> insightContext!=null&&brewContext==null&&explicitDemand==null;
        };
    }
}
