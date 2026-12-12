package com.wangchen.moderation;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wangchen.common.BusinessException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import org.springframework.core.io.ClassPathResource;

/** JSON sections are additive; an extra file can supply just {"keywords":{"AD":[...]}}. */
final class ModerationRules {
    record Match(ModerationCategory category, String rule) { }
    private record Regex(Match match, Pattern pattern) { }
    private record Config(Map<ModerationCategory, List<String>> keywords, List<String> whitelist,
                          Map<ModerationCategory, List<String>> patterns) { }
    private static final ObjectMapper JSON = new ObjectMapper()
            .enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
    private final KeywordIndex index;
    private final List<Regex> patterns;

    static ModerationRules load(String extraPath) {
        try (var input = new ClassPathResource("moderation/rules.json").getInputStream()) {
            List<Config> sources = new ArrayList<>();
            sources.add(read(input));
            if (!extraPath.isBlank()) {
                try (var extra = Files.newInputStream(Path.of(extraPath))) {
                    sources.add(read(extra));
                }
            }
            return new ModerationRules(sources);
        } catch (IOException | RuntimeException error) {
            // Jackson and PatternSyntaxException can include private rules or the file path.
            throw new IllegalStateException("合规配置读取或校验失败");
        }
    }

    private static Config read(InputStream input) throws IOException {
        var node = JSON.readTree(input);
        if (node == null || !node.isObject() || node.isEmpty()) throw new IllegalArgumentException();
        for (var field : node.properties()) {
            var value = field.getValue();
            if (field.getKey().equals("whitelist")) validateList(value);
            else {
                if (!value.isObject()) throw new IllegalArgumentException();
                value.forEach(ModerationRules::validateList);
            }
        }
        return JSON.treeToValue(node, Config.class);
    }

    private static void validateList(JsonNode values) {
        if (!values.isArray()) throw new IllegalArgumentException();
        for (var entry : values) {
            if (!entry.isTextual() || entry.textValue().isBlank()) throw new IllegalArgumentException();
        }
    }

    private ModerationRules(List<Config> sources) {
        var words = new EnumMap<ModerationCategory, List<String>>(ModerationCategory.class);
        List<String> allowed = new ArrayList<>();
        List<Regex> regexes = new ArrayList<>();
        for (Config source : sources) {
            if (source.keywords() != null) source.keywords().forEach((category, entries) ->
                    addTerms(words.computeIfAbsent(category, unused -> new ArrayList<>()), entries));
            if (source.whitelist() != null) addTerms(allowed, source.whitelist());
            if (source.patterns() != null) source.patterns().forEach((category, entries) -> {
                for (String expression : entries) {
                    var pattern = Pattern.compile(expression);
                    if (pattern.matcher("").find()) throw new IllegalArgumentException();
                    regexes.add(new Regex(new Match(category, category + ":regex:" + regexes.size()), pattern));
                }
            });
        }
        for (var category : ModerationCategory.values()) {
            if (words.getOrDefault(category, List.of()).isEmpty()
                    && regexes.stream().noneMatch(r -> r.match().category() == category)) {
                throw new IllegalArgumentException();
            }
        }
        if (allowed.isEmpty()) throw new IllegalArgumentException();
        index = new KeywordIndex(words, allowed);
        patterns = List.copyOf(regexes);
    }

    private static void addTerms(List<String> target, List<String> entries) {
        for (String word : entries) {
            String standard = normalize(word);
            String compact = compact(standard, false);
            if (compact.isBlank()) throw new IllegalArgumentException();
            target.add(standard);
            if (!compact.equals(standard)) target.add(compact);
        }
    }

    Match match(String input) {
        String standard = normalize(input);
        String compact = compact(standard, false);
        if (standard.isBlank()) throw new BusinessException(40000, "文本不能仅含空白或不可见字符");
        Match hit = index.find(standard);
        // A separator can split an allowed phrase (击 杀) without splitting a shorter
        // blocked word (杀). All terms have compact forms; resolve violence spans there.
        if (!standard.equals(compact) && (hit == null || hit.category() == ModerationCategory.VIOLENCE)) {
            hit = index.find(compact);
        }
        if (hit != null) return hit;
        String link = standard.equals(compact) ? standard : compact(standard, true);
        for (Regex regex : patterns) {
            Pattern pattern = regex.pattern();
            if (pattern.matcher(standard).find()
                    || (!standard.equals(compact) && pattern.matcher(compact).find())
                    || (regex.match().category() == ModerationCategory.LINK
                        && !standard.equals(link) && !compact.equals(link) && pattern.matcher(link).find())) {
                return regex.match();
            }
        }
        return null;
    }

    private static String normalize(String input) {
        String value = Normalizer.normalize(input, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT);
        StringBuilder result = new StringBuilder(value.length());
        value.codePoints().filter(c -> Character.getType(c) != Character.FORMAT
                && !Character.isISOControl(c) && c != 0x034f && !(c >= 0xfe00 && c <= 0xfe0f)
                && !(c >= 0xe0100 && c <= 0xe01ef)).forEach(result::appendCodePoint);
        return result.toString();
    }

    private static String compact(String value, boolean link) {
        StringBuilder result = new StringBuilder(value.length());
        value.codePoints().filter(c -> Character.isLetterOrDigit(c)
                || (link && (c == '.' || c == '。' || c == ':' || c == '/'))).forEach(result::appendCodePoint);
        return result.toString();
    }
}
