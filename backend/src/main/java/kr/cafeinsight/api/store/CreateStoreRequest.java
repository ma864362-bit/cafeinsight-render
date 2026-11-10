package kr.cafeinsight.api.store;

import jakarta.validation.constraints.NotBlank;

public record CreateStoreRequest(
        @NotBlank String name,
        @NotBlank String region,
        @NotBlank String areaType,
        @NotBlank String manager,
        @NotBlank String hours
) {}