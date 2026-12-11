package com.wangchen.gm;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.JsonDeserializer;
import com.fasterxml.jackson.databind.JsonMappingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import java.io.IOException;
import java.util.Set;

@JsonDeserialize(using = GmPlayerSectRequest.Deserializer.class)
public record GmPlayerSectRequest(long playerId, String sectName, String sectTitle) {
    public static final class Deserializer extends JsonDeserializer<GmPlayerSectRequest> {
        private static final Set<String> FIELDS = Set.of("playerId", "sectName", "sectTitle");

        @Override
        public GmPlayerSectRequest deserialize(JsonParser parser, DeserializationContext context) throws IOException {
            JsonNode body = parser.getCodec().readTree(parser);
            if (!body.isObject()) throw JsonMappingException.from(parser, "请求必须为对象");
            var names = body.fieldNames();
            while (names.hasNext()) {
                if (!FIELDS.contains(names.next())) throw JsonMappingException.from(parser, "存在未知的宗门参数");
            }
            JsonNode id = body.path("playerId");
            if (!id.isIntegralNumber() || !id.canConvertToLong()) {
                throw JsonMappingException.from(parser, "playerId 必须为整数");
            }
            return new GmPlayerSectRequest(id.longValue(), text(body, "sectName", parser),
                    text(body, "sectTitle", parser));
        }

        private static String text(JsonNode body, String field, JsonParser parser) throws JsonMappingException {
            JsonNode value = body.path(field);
            if (value.isMissingNode() || value.isNull()) return null;
            if (!value.isTextual()) throw JsonMappingException.from(parser, field + " 必须为文本");
            return value.textValue();
        }
    }
}
