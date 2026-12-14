package com.wangchen.item;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.databind.JsonNode;
import com.wangchen.common.BusinessException;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;

public record ItemRecycleRequest(
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED,
                description = "1 至 50 个不同的背包装备 ID，均为正整数") List<Long> itemIds) {
    // Preserve duplicates for the versioned endpoint and reject Jackson's numeric coercions.
    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    public static ItemRecycleRequest parse(JsonNode body) {
        JsonNode values = body.path("itemIds");
        if (!values.isArray()) throw new IllegalArgumentException("itemIds 必须为数组");
        List<Long> ids = new ArrayList<>(values.size());
        for (JsonNode id : values) {
            if (!id.isIntegralNumber() || !id.canConvertToLong() || id.longValue() <= 0) {
                throw new IllegalArgumentException("装备 ID 必须为正整数");
            }
            ids.add(id.longValue());
        }
        return new ItemRecycleRequest(List.copyOf(ids));
    }

    public List<Long> ids() {
        return normalize(itemIds);
    }

    static List<Long> normalize(List<Long> ids) {
        if (ids == null || ids.stream().anyMatch(id -> id == null || id <= 0)) throw invalid();
        var unique = new TreeSet<>(ids);
        if (unique.isEmpty() || unique.size() > 50) throw invalid();
        return List.copyOf(unique);
    }

    private static BusinessException invalid() {
        return new BusinessException(400, "itemIds 必须为正整数数组，去重后包含 1 至 50 件物品");
    }
}
