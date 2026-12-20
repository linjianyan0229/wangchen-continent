package com.wangchen.item;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.LongUnaryOperator;

/** Rolls distinct weighted affixes once; persisted affixes, including [], are never rerolled. */
public final class EquipmentAffixGenerator {
    private static final Set<String> STATS = Set.of(
            "maxHp", "maxMp", "atk", "def", "spd");
    private final ObjectMapper mapper;
    private final LongUnaryOperator random;

    public EquipmentAffixGenerator(ObjectMapper mapper) {
        this(mapper, bound -> ThreadLocalRandom.current().nextLong(bound));
    }

    EquipmentAffixGenerator(ObjectMapper mapper, LongUnaryOperator random) {
        this.mapper = mapper;
        this.random = random;
    }

    public ObjectNode initialize(JsonNode config, JsonNode extraData) {
        if (extraData != null && !extraData.isObject()) {
            throw new IllegalStateException("装备附加数据必须是对象");
        }
        ObjectNode result = extraData == null ? mapper.createObjectNode() : extraData.deepCopy();
        if (result.has("affixes")) {
            if (!result.path("affixes").isArray()) throw new IllegalStateException("装备词条数据无效");
            return result;
        }
        int count = integer(config.path("affixRollCount").isMissingNode()
                ? mapper.getNodeFactory().numberNode(0) : config.path("affixRollCount"));
        JsonNode source = config.path("affixPool");
        if (count < 0 || (!source.isMissingNode() && !source.isArray()) || count > source.size()) {
            throw new IllegalStateException("装备词条数量配置无效");
        }
        List<JsonNode> pool = new ArrayList<>();
        Set<String> codes = new HashSet<>();
        for (JsonNode affix : source) {
            String code = text(affix, "code");
            text(affix, "name");
            if (!codes.add(code) || !STATS.contains(text(affix, "stat"))
                    || integer(affix.path("min")) < 0
                    || integer(affix.path("max")) < integer(affix.path("min"))
                    || integer(affix.path("weight")) <= 0) {
                throw new IllegalStateException("装备词条范围或权重配置无效");
            }
            pool.add(affix);
        }
        ArrayNode affixes = result.putArray("affixes");
        for (int i = 0; i < count; i++) affixes.add(draw(pool));
        return result;
    }

    /** Roll one weighted affix while excluding codes already present on this item. */
    public ObjectNode rollDistinct(JsonNode config, JsonNode existing) {
        JsonNode source = config.path("affixPool");
        Set<String> excluded = new HashSet<>();
        if (existing != null && existing.isArray())
            existing.forEach(row -> excluded.add(row.path("code").asText()));
        List<JsonNode> pool = new ArrayList<>();
        for (JsonNode affix : source) if (!excluded.contains(affix.path("code").asText())) pool.add(affix);
        if (pool.isEmpty()) throw new IllegalStateException("装备没有可用的不同词条");
        return draw(pool);
    }

    private ObjectNode draw(List<JsonNode> pool) {
        long total = pool.stream().mapToLong(a -> a.path("weight").longValue()).sum();
        long ticket = roll(total);
        int selected = 0;
        while ((ticket -= pool.get(selected).path("weight").longValue()) >= 0) selected++;
        JsonNode affix = pool.remove(selected);
        int min = affix.path("min").intValue(), max = affix.path("max").intValue();
        int value = Math.toIntExact(min + roll((long) max - min + 1));
        return mapper.createObjectNode().put("code", affix.path("code").textValue())
                .put("name", affix.path("name").textValue()).put("stat", affix.path("stat").textValue())
                .put("value", value);
    }

    private long roll(long bound) {
        long value = random.applyAsLong(bound);
        if (value < 0 || value >= bound) throw new IllegalStateException("装备随机数越界");
        return value;
    }

    private static int integer(JsonNode value) {
        if (!value.isIntegralNumber() || !value.canConvertToInt()) {
            throw new IllegalStateException("装备词条需为整数");
        }
        return value.intValue();
    }

    private static String text(JsonNode value, String field) {
        JsonNode text = value.path(field);
        if (!text.isTextual() || text.textValue().isBlank()) {
            throw new IllegalStateException("装备词条缺少 " + field);
        }
        return text.textValue();
    }
}
