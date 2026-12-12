package com.wangchen.moderation;

import com.wangchen.common.BusinessException;
import com.wangchen.common.TimeProvider;
import com.wangchen.gamedata.GameDataRegistry;
import com.wangchen.gm.GmService;
import com.wangchen.idle.StaminaSettings;
import cn.dev33.satoken.stp.StpUtil;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class ContentModerationTest {
    private final ModerationRules rules = ModerationRules.load("");

    @ParameterizedTest
    @CsvSource({
        "PORN,成 人*网/站", "PORN,涩情", "EXPLICIT,看裸_照", "VIOLENCE,我要杀了你",
        "GREY_MARKET,售外～挂", "GREY_MARKET,刷\u200b单", "POLITICS,政.治*宣-传",
        "AD,加 Ｖ", "AD,Ｖ.Ｘ：abc123", "AD,１ ３８-００１３.８０００", "AD,扣_扣_群",
        "LINK,w w w . xxx . com", "LINK,xxx点com", "LINK,来试试 x y z 。 c n 吧",
        "LINK,ｈＴｔＰｓ：／／例子", "LINK,f t p : / / host", "LINK,foo.b/a*r.ＸＹＺ",
        "LINK,127.0.0.1:8080", "LINK,t.cn/abc", "LINK,域名abc.g g"
    })
    void sevenCategoriesAndObfuscations(ModerationCategory category, String text) {
        assertThat(rules.match(text)).as(text).isNotNull().extracting(ModerationRules.Match::category).isEqualTo(category);
    }

    @ParameterizedTest
    @ValueSource(strings = {"击杀赤眼妖狼，斩杀妖兽，血啸、身死道消、引雷、赤炎", "刚好1.5秒，收100灵石", "😀" , "青云宗内门弟子", "ＨＰ + 30，MP + 20", "道友一起去幽雾竹林？"})
    void gameplayRemainsAvailable(String text) { assertThat(rules.match(text)).isNull(); }

    @Test
    void whitelistHasLocalScopeAndFailureLinksPreserveSuffixHits(@TempDir Path dir) throws IOException {
        Path extra = dir.resolve("extra.json");
        Files.writeString(extra, """
                {"keywords":{"VIOLENCE":["杀","斩杀妖兽后威胁"],"AD":["青云宗测试","云宗"]}}
                """);
        var merged = ModerationRules.load(extra.toString());
        assertThat(merged.match("击 杀，斩-杀妖兽")).isNull();
        assertThat(merged.match("斩杀妖兽后威胁").category()).isEqualTo(ModerationCategory.VIOLENCE);
        assertThat(merged.match("击杀后加微").category()).isEqualTo(ModerationCategory.AD);
        assertThat(merged.match("青云宗").rule()).isEqualTo("云宗");
        assertThat(merged.match("引雷后发abc.com").category()).isEqualTo(ModerationCategory.LINK);
    }

    @Test
    void gmOnlyPublishesWhenBothSourcesValidate(@TempDir Path dir) throws IOException {
        Path extra = dir.resolve("private.json");
        Files.writeString(extra, "{\"keywords\":{\"AD\":[\"旧配置\"]}}");
        var jdbc = mock(JdbcTemplate.class);
        var registry = mock(GameDataRegistry.class);
        var time = mock(TimeProvider.class);
        var moderation = new ContentModerationService(jdbc, time, mock(ModerationAudit.class), extra.toString());
        var gm = new GmService(jdbc, null, null, registry, null, time, new StaminaSettings(12), moderation);
        when(jdbc.queryForList("SELECT status, role FROM users WHERE id = ?", 7L))
                .thenReturn(List.of(Map.of("status", 1, "role", "GM")));
        try (var login = mockStatic(StpUtil.class)) {
            login.when(StpUtil::getLoginIdAsLong).thenReturn(7L);
            Files.writeString(extra, "{\"patterns\":{\"AD\":[\"[\"]}}");
            assertThatThrownBy(gm::reload).isInstanceOf(BusinessException.class);
            verifyNoInteractions(registry);
            Files.writeString(extra, "{\"patterns\":{\"AD\":[\"新配置[0-9]\"]}}");
            when(registry.reload()).thenThrow(new IllegalStateException()).thenReturn("v2");
            assertThatThrownBy(gm::reload).isInstanceOf(BusinessException.class);
            assertRejected(moderation, "旧配置");
            moderation.check(7, null, ModerationScene.DAO_NAME, "新配置1");
            assertThat(gm.reload()).containsEntry("versionHash", "v2");
            moderation.check(7, null, ModerationScene.DAO_NAME, "旧配置");
            assertRejected(moderation, "新配置1");
            assertRejected(moderation, "外挂");
        }
    }

    private void assertRejected(ContentModerationService service, String text) {
        assertThatThrownBy(() -> service.check(7, null, ModerationScene.DAO_NAME, text))
                .isInstanceOfSatisfying(BusinessException.class, ex -> assertThat(ex.getCode()).isEqualTo(40020));
    }
}
