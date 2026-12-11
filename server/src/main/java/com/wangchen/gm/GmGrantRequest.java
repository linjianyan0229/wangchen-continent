package com.wangchen.gm;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.JsonDeserializer;
import com.fasterxml.jackson.databind.JsonMappingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import java.io.IOException;
import java.util.Set;

/** Reject coercion of fractional numbers, strings and nulls before validating grant limits. */
@JsonDeserialize(using = GmGrantRequest.Deserializer.class)
public record GmGrantRequest(long playerId, Long exp, Long spiritStones, Integer stamina,
                             String itemCode, Integer quantity) {
    public static final class Deserializer extends JsonDeserializer<GmGrantRequest> {
        private static final Set<String> FIELDS = Set.of(
                "playerId", "exp", "spiritStones", "stamina", "itemCode", "quantity");

        @Override
        public GmGrantRequest deserialize(JsonParser parser, DeserializationContext context) throws IOException {
            JsonNode body = parser.getCodec().readTree(parser);
            if (!body.isObject()) throw JsonMappingException.from(parser, "请求必须为对象");
            var names = body.fieldNames();
            while (names.hasNext()) {
                if (!FIELDS.contains(names.next())) {
                    throw JsonMappingException.from(parser, "存在未知的 GM 发放参数");
                }
            }
            Long playerId = integer(body, "playerId", parser);
            if (playerId == null) throw JsonMappingException.from(parser, "请提供 playerId");
            String itemCode = null;
            if (body.has("itemCode")) {
                if (!body.get("itemCode").isTextual()) {
                    throw JsonMappingException.from(parser, "itemCode 必须为字符串");
                }
                itemCode = body.get("itemCode").textValue();
            }
            return new GmGrantRequest(playerId, integer(body, "exp", parser),
                    integer(body, "spiritStones", parser), intValue(body, "stamina", parser),
                    itemCode, intValue(body, "quantity", parser));
        }

        private static Long integer(JsonNode body, String field, JsonParser parser) throws JsonMappingException {
            JsonNode value = body.get(field);
            if (value == null) return null;
            if (!value.isIntegralNumber() || !value.canConvertToLong()) {
                throw JsonMappingException.from(parser, field + " 必须为有效整数");
            }
            return value.longValue();
        }

        private static Integer intValue(JsonNode body, String field, JsonParser parser) throws JsonMappingException {
            Long value = integer(body, field, parser);
            if (value == null) return null;
            if (value < Integer.MIN_VALUE || value > Integer.MAX_VALUE) {
                throw JsonMappingException.from(parser, field + " 超出整数范围");
            }
            return value.intValue();
        }
    }
}
