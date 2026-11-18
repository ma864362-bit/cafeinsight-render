package kr.cafeinsight.api.store;

public record StoreDto(
        String id,
        String name,
        String region,
        String area,
        String areaType,
        String code,
        String status,
        String manager,
        String hours,
        boolean deletable
) {}
