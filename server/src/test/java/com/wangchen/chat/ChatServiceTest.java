package com.wangchen.chat;

import cn.dev33.satoken.stp.StpUtil;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wangchen.common.BusinessException;
import com.wangchen.common.GlobalExceptionHandler;
import com.wangchen.common.TimeProvider;
import com.wangchen.moderation.ContentModerationService;
import com.wangchen.moderation.ModerationScene;
import com.wangchen.player.PlayerAccess;
import com.wangchen.player.PlayerEntity;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class ChatServiceTest {
    private static final long PLAYER_ID = 42L;
    private static final long USER_ID = 7L;
    private static final Instant NOW = Instant.parse("2026-12-11T04:00:00Z");

    private final ObjectMapper json = new ObjectMapper();
    private final PlayerAccess access = mock(PlayerAccess.class);
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final TimeProvider time = mock(TimeProvider.class);
    private final AtomicReference<Instant> lastWorldAt = new AtomicReference<>();
    private final List<ChatMessage> saved = new ArrayList<>();
    private final List<String> calls = new ArrayList<>();
    private ChatService chats;

    @BeforeEach
    void setUp() throws Exception {
        PlayerEntity player = new PlayerEntity();
        player.setId(PLAYER_ID);
        player.setUserId(USER_ID);
        player.setDaoName("青云客");
        when(access.lockPlayer(PLAYER_ID)).thenAnswer(invocation -> {
            calls.add("lock");
            return player;
        });
        when(access.lockCurrent()).thenReturn(player);
        when(jdbc.queryForList(anyString(), eq(Integer.class), eq(USER_ID))).thenAnswer(invocation -> {
            calls.add("active");
            return List.of(1);
        });
        when(time.now()).thenAnswer(invocation -> {
            calls.add("time");
            return NOW;
        });
        when(jdbc.query(anyString(), org.mockito.ArgumentMatchers.<RowMapper<Instant>>any(), eq(PLAYER_ID), eq("WORLD")))
                .thenAnswer(invocation -> {
                    String sql = invocation.getArgument(0);
                    assertThat(sql).contains("WHERE sender_id = ? AND channel = ?",
                            "ORDER BY created_at DESC, id DESC LIMIT 1");
                    calls.add("latest");
                    if (lastWorldAt.get() == null) return List.of();
                    ResultSet row = mock(ResultSet.class);
                    when(row.getTimestamp("created_at")).thenReturn(Timestamp.from(lastWorldAt.get()));
                    RowMapper<Instant> mapper = invocation.getArgument(1);
                    return List.of(mapper.mapRow(row, 0));
                });
        stubInserts(jdbc, saved);
        chats = new ChatService(access, jdbc, time);
    }

    @Test
    void sendLocksBeforeCheckingAccountAndUsesOnlyStoredIdentity() throws Exception {
        ChatMessage message = chats.send(PLAYER_ID, json.readTree("""
                {"channel":"WORLD","content":"  道友好  ","senderId":999,"playerId":999,
                 "senderName":"伪造身份","targetId":123,"id":999,"createdAt":"2000-01-01T00:00:00Z"}
                """));
        assertThat(message).isEqualTo(new ChatMessage(1, "WORLD", PLAYER_ID, "青云客", "道友好", NOW));
        assertThat(calls).containsExactly("lock", "active", "latest", "time", "insert");
        verify(access).lockPlayer(PLAYER_ID);
    }

    @Test
    void throttleUsesPersistedWorldTimeAcrossServiceInstancesAndAllowsExactBoundary() {
        ChatMessage first = chats.send(PLAYER_ID, payload("第一条"));
        lastWorldAt.set(first.createdAt());
        ChatService anotherConnection = new ChatService(access, jdbc, time);
        when(time.now()).thenReturn(NOW.plusMillis(1499));
        assertCode(() -> anotherConnection.send(PLAYER_ID, payload("太快")), 42900);
        when(time.now()).thenReturn(NOW.plusMillis(1500));
        assertThat(anotherConnection.send(PLAYER_ID, payload("刚好")).createdAt())
                .isEqualTo(NOW.plusMillis(1500));
        assertThat(saved).extracting(ChatMessage::content).containsExactly("第一条", "刚好");
    }

    @Test
    void futureStoredTimestampStillThrottlesAndMissingOrInactiveAccountCannotSend() {
        lastWorldAt.set(NOW.plusSeconds(60));
        assertCode(() -> chats.send(PLAYER_ID, payload("时钟回退")), 42900);
        when(jdbc.queryForList(anyString(), eq(Integer.class), eq(USER_ID))).thenReturn(List.of(0));
        assertCode(() -> chats.send(PLAYER_ID, payload("已停用")), 40300);
        when(jdbc.queryForList(anyString(), eq(Integer.class), eq(USER_ID))).thenReturn(List.of());
        assertCode(() -> chats.send(PLAYER_ID, payload("账号已删除")), 40100);
        assertThat(saved).isEmpty();
    }

    @Test
    void missingCharacterCannotReachAccountOrMessageQueries() {
        when(access.lockPlayer(PLAYER_ID)).thenThrow(new BusinessException(404, "角色不存在"));
        clearInvocations(jdbc, time);
        assertCode(() -> chats.send(PLAYER_ID, payload("无角色")), 404);
        verifyNoInteractions(jdbc, time);
    }

    @Test
    void acceptsFiveHundredUnicodeCodePointsIncludingSurrogatePairs() {
        String supplementary = new String(Character.toChars(0x1F600)).repeat(500);
        assertThat(chats.send(PLAYER_ID, payload(" " + supplementary + " ")).content()).isEqualTo(supplementary);
        assertThat(chats.send(PLAYER_ID, payload("道".repeat(500))).content()).hasSize(500);
        assertThat(saved).hasSize(2);
    }

    @Test
    void rejectsOversizeBlankControlAndMalformedUnicodeBeforeReadingThrottle() {
        String supplementary = new String(Character.toChars(0x1F600));
        for (String invalid : List.of("", "   ", "　", "道".repeat(501), supplementary.repeat(501),
                " ".repeat(4097) + "道", "前\n后", "前\t后", "前\r后",
                ((char) 0) + "道", "道" + ((char) 0x7F), "道" + ((char) 0x85),
                String.valueOf((char) 0xD800), String.valueOf((char) 0xDC00))) {
            assertCode(() -> chats.send(PLAYER_ID, payload(invalid)), 40000);
        }
        assertThat(calls).doesNotContain("latest", "time", "insert");
        assertThat(saved).isEmpty();
    }

    @Test
    void rejectsUnsupportedChannelsNonObjectPayloadsAndNonTextContent() throws Exception {
        for (String channel : List.of("SYSTEM", "PRIVATE", "world", "", " WORLD")) {
            assertCode(() -> chats.send(PLAYER_ID, json.createObjectNode()
                    .put("channel", channel).put("content", "消息")), 40000);
        }
        for (String supplied : List.of("null", "[]", "1", "{}",
                "{\"channel\":true,\"content\":\"消息\"}", "{\"channel\":\"WORLD\"}",
                "{\"channel\":\"WORLD\",\"content\":1}", "{\"channel\":\"WORLD\",\"content\":null}")) {
            JsonNode node = json.readTree(supplied);
            assertCode(() -> chats.send(PLAYER_ID, node), 40000);
        }
        assertCode(() -> chats.send(PLAYER_ID, null), 40000);
        assertThat(saved).isEmpty();
        assertThat(calls).doesNotContain("latest", "time");
    }

    @Test
    void historyPagesAreBoundedExclusiveAndAscendingWithNullableSystemSender() throws Exception {
        ChatMessage newer = new ChatMessage(9, "WORLD", PLAYER_ID, "青云客", "较新", NOW);
        ChatMessage older = new ChatMessage(7, "WORLD", PLAYER_ID, "青云客", "较早", NOW);
        when(jdbc.query(anyString(), org.mockito.ArgumentMatchers.<RowMapper<ChatMessage>>any(),
                eq("WORLD"), eq(10L), eq(2))).thenAnswer(invocation -> {
                    assertThat((String) invocation.getArgument(0)).contains("channel = ?", "AND target_id IS NULL",
                            "AND id < ? ORDER BY id DESC LIMIT ?");
                    RowMapper<ChatMessage> mapper = invocation.getArgument(1);
                    return List.of(mapper.mapRow(row(newer), 0), mapper.mapRow(row(older), 1));
                });
        assertThat(chats.history("WORLD", 2, 10L)).containsExactly(older, newer);
        ChatMessage system = new ChatMessage(11, "SYSTEM", null, "天道传闻", "破境成功", NOW);
        when(jdbc.query(anyString(), org.mockito.ArgumentMatchers.<RowMapper<ChatMessage>>any(),
                eq("SYSTEM"), eq(50))).thenAnswer(invocation -> {
                    assertThat((String) invocation.getArgument(0)).contains("channel = ?", "AND target_id IS NULL",
                            "ORDER BY id DESC LIMIT ?").doesNotContain("id < ?");
                    RowMapper<ChatMessage> mapper = invocation.getArgument(1);
                    return List.of(mapper.mapRow(row(system), 0));
                });
        assertThat(chats.history("SYSTEM", 50, null)).containsExactly(system);
        verify(access, times(2)).lockCurrent();
    }

    @Test
    void closedChannelsInvalidLimitsAndInvalidCursorsNeverReadMessages() {
        clearInvocations(jdbc);
        for (String channel : new String[] {null, "PRIVATE", "world", "SYSTEM OR 1=1", ""}) {
            assertCode(() -> chats.history(channel, 50, null), 40000);
        }
        for (int limit : new int[] {Integer.MIN_VALUE, 0, 101, Integer.MAX_VALUE}) {
            assertCode(() -> chats.history("WORLD", limit, null), 40000);
        }
        for (long cursor : new long[] {0, -1, Long.MIN_VALUE}) {
            assertCode(() -> chats.history("WORLD", 50, cursor), 40000);
        }
        verifyNoInteractions(jdbc);
    }

    @Test
    void historyChecksCurrentAccountAndCharacterThroughExistingAccessService() {
        ChatService authenticated = new ChatService(new PlayerAccess(jdbc), jdbc, time);
        try (MockedStatic<StpUtil> login = mockStatic(StpUtil.class)) {
            login.when(StpUtil::getLoginIdAsLong).thenReturn(USER_ID);
            when(jdbc.queryForList(anyString(), eq(Integer.class), eq(USER_ID))).thenReturn(List.of());
            assertCode(() -> authenticated.history("WORLD", 50, null), 401);
            when(jdbc.queryForList(anyString(), eq(Integer.class), eq(USER_ID))).thenReturn(List.of(0));
            assertCode(() -> authenticated.history("WORLD", 50, null), 403);
            when(jdbc.queryForList(anyString(), eq(Integer.class), eq(USER_ID))).thenReturn(List.of(1));
            assertCode(() -> authenticated.history("WORLD", 50, null), 404);
            login.verify(StpUtil::getLoginIdAsLong, times(3));
        }
    }

    @Test
    void historyRestReturnsStandardArrayAndDefaultOrExplicitParameters() throws Exception {
        ChatService service = mock(ChatService.class);
        MockMvc mvc = mvc(service);
        when(service.history("WORLD", 50, null)).thenReturn(List.of(
                new ChatMessage(5, "WORLD", PLAYER_ID, "青云客", "道友好", NOW)));
        when(service.history("SYSTEM", 100, Long.MAX_VALUE)).thenReturn(List.of());
        mvc.perform(get("/api/chat/history"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data").isArray()).andExpect(jsonPath("$.data[0].id").value(5))
                .andExpect(jsonPath("$.data[0].senderId").value(PLAYER_ID))
                .andExpect(jsonPath("$.data[0].content").value("道友好"))
                .andExpect(jsonPath("$.data[0].createdAt").exists());
        mvc.perform(get("/api/chat/history").param("channel", "SYSTEM").param("limit", "100")
                        .param("beforeId", Long.toString(Long.MAX_VALUE)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data").isEmpty());
        verify(service).history("WORLD", 50, null);
        verify(service).history("SYSTEM", 100, Long.MAX_VALUE);
        mvc.perform(post("/api/chat/send")).andExpect(status().isNotFound());
        mvc.perform(post("/api/chat/announce")).andExpect(status().isNotFound());
    }

    @Test
    void historyRestRejectsNonIntegralOrNonCanonicalAndOverflowParameters() throws Exception {
        ChatService service = mock(ChatService.class);
        MockMvc mvc = mvc(service);
        for (String invalid : List.of("", "0", "-1", "101", "1.0", "1e1", "+1", " 1", "01", "2147483648")) {
            mvc.perform(get("/api/chat/history").param("limit", invalid))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value(40000));
        }
        for (String invalid : List.of("", "0", "-1", "1.0", "1e1", "+1", " 1", "01",
                "9223372036854775808", "99999999999999999999")) {
            mvc.perform(get("/api/chat/history").param("beforeId", invalid))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value(40000));
        }
        verifyNoInteractions(service);
        mvc(chats).perform(get("/api/chat/history").param("channel", "SECT"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value(40000));
    }

    @Test
    void announceSavesSystemIdentityThenPublishesExactPersistedMessage() throws Exception {
        ApplicationEventPublisher publisher = mock(ApplicationEventPublisher.class);
        doAnswer(invocation -> {
            SystemMessageCreated event = invocation.getArgument(0);
            assertThat(saved).containsExactly(event.message());
            calls.add("event");
            return null;
        }).when(publisher).publishEvent(any(SystemMessageCreated.class));
        SystemMessageService systems = new SystemMessageService(jdbc, time, publisher);
        ChatMessage message = systems.announce("  有道友破境成功  ");
        assertThat(message).isEqualTo(new ChatMessage(1, "SYSTEM", null, "天道传闻", "有道友破境成功", NOW));
        verify(publisher).publishEvent(new SystemMessageCreated(message));
        assertThat(calls).containsExactly("time", "insert", "event");
        assertCode(() -> systems.announce("\n伪造播报"), 40000);
        assertCode(() -> systems.announce(null), 40000);
        verifyNoMoreInteractions(publisher);
    }

    @Test
    void failedSystemInsertCannotPublishEvent() {
        ApplicationEventPublisher publisher = mock(ApplicationEventPublisher.class);
        doThrow(new IllegalStateException("insert failed")).when(jdbc).queryForObject(anyString(),
                org.mockito.ArgumentMatchers.<RowMapper<ChatMessage>>any(), any(Object[].class));
        SystemMessageService systems = new SystemMessageService(jdbc, time, publisher);
        assertThatThrownBy(() -> systems.announce("播报")).isInstanceOf(IllegalStateException.class);
        verifyNoInteractions(publisher);
    }

    @Test
    void systemAnnouncementJoinsCallerTransactionAndOnlyCommittedEventReachesListener() throws Exception {
        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext(SystemTestConfig.class)) {
            JdbcTemplate transactionJdbc = context.getBean(JdbcTemplate.class);
            List<ChatMessage> inserts = new ArrayList<>();
            stubInserts(transactionJdbc, inserts);
            SystemMessageService systems = context.getBean(SystemMessageService.class);
            CommittedMessages listener = context.getBean(CommittedMessages.class);
            Connection connection = context.getBean(Connection.class);
            TransactionTemplate transaction = new TransactionTemplate(context.getBean(PlatformTransactionManager.class));
            AtomicReference<ChatMessage> announced = new AtomicReference<>();
            transaction.executeWithoutResult(status -> {
                assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isTrue();
                announced.set(systems.announce("提交后播报"));
                assertThat(listener.messages).isEmpty();
                try {
                    verify(connection, never()).commit();
                } catch (java.sql.SQLException error) {
                    throw new AssertionError(error);
                }
            });
            assertThat(listener.messages).containsExactly(announced.get());
            verify(connection, times(1)).commit();
            transaction.executeWithoutResult(status -> {
                systems.announce("必须随外层回滚");
                assertThat(listener.messages).hasSize(1);
                status.setRollbackOnly();
            });
            assertThat(listener.messages).containsExactly(announced.get());
            verify(connection, times(1)).commit();
            verify(connection, times(1)).rollback();
        }
    }

    @Test
    void nonMembersCannotSendOrReadEvenWithAnExplicitTarget() {
        var payload = json.createObjectNode().put("channel", "SECT").put("targetId", 999).put("content", "问道");
        assertCode(() -> chats.send(PLAYER_ID, payload), 40000);
        assertCode(() -> chats.history("SECT", 50, null), 40000);
        assertThat(calls).doesNotContain("latest", "insert");
        assertThat(saved).isEmpty();
    }

    @Test
    void sectUsesCurrentMembershipAndServerIdentityAndChecksModerationBeforePersistence() {
        var moderation = mock(ContentModerationService.class);
        var service = new ChatService(access, jdbc, time, moderation);
        when(jdbc.queryForList(contains("FROM sect_members"), eq(Long.class), eq(PLAYER_ID))).thenReturn(List.of(8L));
        var payload = json.createObjectNode().put("channel", "SECT").put("targetId", 999).put("sectId", 999)
                .put("senderId", 999).put("senderName", "伪造").put("content", "  宗门问道  ");
        ChatMessage sent = service.send(PLAYER_ID, payload);
        assertThat(sent).isEqualTo(new ChatMessage(1, "SECT", PLAYER_ID, "青云客", "宗门问道", NOW, 8L));
        verify(moderation).check(USER_ID, PLAYER_ID, ModerationScene.SECT_CHAT, "宗门问道");
        doThrow(new BusinessException(40020, "违规")).when(moderation)
                .check(USER_ID, PLAYER_ID, ModerationScene.SECT_CHAT, "加微");
        assertCode(() -> service.send(PLAYER_ID, payload.put("content", "加微")), 40020);
        assertThat(saved).containsExactly(sent);
    }

    @Test
    void teamChatUsesCurrentRoomAndModerationAndRejectsNonmembers() {
        var moderation = mock(ContentModerationService.class);
        var service = new ChatService(access, jdbc, time, moderation);
        var payload = json.createObjectNode().put("channel", "TEAM").put("targetId", 111).put("content", "协同破阵");
        when(jdbc.queryForList(contains("FROM secret_team_members"), eq(Long.class), eq(PLAYER_ID)))
                .thenReturn(List.of(27L), List.of(), List.of());
        assertThat(service.send(PLAYER_ID, payload).targetId()).isEqualTo(27L);
        verify(moderation).check(USER_ID, PLAYER_ID, ModerationScene.TEAM_CHAT, "协同破阵");
        assertCode(() -> service.send(PLAYER_ID, payload), 40000);
        assertCode(() -> service.history("TEAM", 10, null), 40000);
        assertThat(saved).hasSize(1);
    }

    @Test
    void muteUsesNonLoginErrorAndIsCheckedBeforeThrottlingOnAllChannels() {
        when(jdbc.queryForList(contains("FROM secret_team_members"), eq(Long.class), eq(PLAYER_ID))).thenReturn(List.of(9L));
        when(jdbc.queryForList(contains("FROM sect_members"), eq(Long.class), eq(PLAYER_ID))).thenReturn(List.of(8L));
        when(jdbc.queryForObject(contains("muted_until"), eq(Timestamp.class), eq(PLAYER_ID), eq(USER_ID)))
                .thenReturn(Timestamp.from(NOW.plusSeconds(10)));
        lastWorldAt.set(NOW);
        for (String channel : List.of("WORLD", "SECT", "TEAM")) {
            assertCode(() -> chats.send(PLAYER_ID, json.createObjectNode().put("channel", channel).put("content", "问道")), 40320);
        }
        assertThat(calls).doesNotContain("latest", "insert");
        when(time.now()).thenReturn(NOW.plusSeconds(10));
        assertThat(chats.send(PLAYER_ID, payload("已解禁")).content()).isEqualTo("已解禁");
    }

    @Test
    void sectCursorHistoryUsesOnlyCurrentSectAndKeepsSystemNotices() throws Exception {
        when(jdbc.queryForList(contains("FROM sect_members"), eq(Long.class), eq(PLAYER_ID)))
                .thenReturn(List.of(8L), List.of(9L), List.of());
        var notice = ChatMessagePersistence.sect(jdbc, 8L, null, "山门传音", "仙门哀讯", NOW);
        assertThat(notice.senderId()).isNull();
        assertThat(notice.targetId()).isEqualTo(8L);
        when(jdbc.query(contains("AND target_id = ? AND id < ? ORDER BY id DESC LIMIT ?"),
                org.mockito.ArgumentMatchers.<RowMapper<ChatMessage>>any(), eq("SECT"), eq(8L), eq(10L), eq(2)))
                .thenAnswer(call -> List.of(call.<RowMapper<ChatMessage>>getArgument(1).mapRow(row(notice), 0)));
        assertThat(chats.history("SECT", 2, 10L)).containsExactly(notice);
        assertThat(chats.history("SECT", 2, null)).isEmpty();
        verify(jdbc).query(contains("AND target_id = ? ORDER BY id DESC LIMIT ?"),
                org.mockito.ArgumentMatchers.<RowMapper<ChatMessage>>any(), eq("SECT"), eq(9L), eq(2));
        assertCode(() -> chats.history("SECT", 2, null), 40000);
    }

    private JsonNode payload(String content) {
        return json.createObjectNode().put("channel", "WORLD").put("content", content);
    }

    private static MockMvc mvc(ChatService service) {
        return MockMvcBuilders.standaloneSetup(new ChatController(service))
                .setControllerAdvice(new GlobalExceptionHandler()).build();
    }

    private void stubInserts(JdbcTemplate target, List<ChatMessage> destination) {
        when(target.queryForObject(anyString(), org.mockito.ArgumentMatchers.<RowMapper<ChatMessage>>any(),
                any(Object[].class))).thenAnswer(invocation -> {
                    String sql = invocation.getArgument(0);
                    assertThat(sql).contains("INSERT INTO chat_messages", "VALUES (?, ?, ?, ?, ?, ?)",
                            "RETURNING id, channel, sender_id, sender_name, content, created_at, target_id");
                    ChatMessage expected = new ChatMessage(destination.size() + 1, invocation.getArgument(2),
                            invocation.getArgument(4), invocation.getArgument(5), invocation.getArgument(6),
                            ((Timestamp) invocation.getArgument(7)).toInstant(), invocation.getArgument(3));
                    RowMapper<ChatMessage> mapper = invocation.getArgument(1);
                    ChatMessage mapped = mapper.mapRow(row(expected), 0);
                    destination.add(mapped);
                    calls.add("insert");
                    return mapped;
                });
    }

    private static ResultSet row(ChatMessage message) throws Exception {
        ResultSet row = mock(ResultSet.class);
        when(row.getLong("id")).thenReturn(message.id());
        when(row.getString("channel")).thenReturn(message.channel());
        when(row.getObject("sender_id", Long.class)).thenReturn(message.senderId());
        when(row.getObject("target_id", Long.class)).thenReturn(message.targetId());
        when(row.getString("sender_name")).thenReturn(message.senderName());
        when(row.getString("content")).thenReturn(message.content());
        when(row.getTimestamp("created_at")).thenReturn(Timestamp.from(message.createdAt()));
        return row;
    }

    private static void assertCode(org.assertj.core.api.ThrowableAssert.ThrowingCallable action, int code) {
        assertThatThrownBy(action).isInstanceOfSatisfying(BusinessException.class,
                error -> assertThat(error.getCode()).isEqualTo(code));
    }

    @TestConfiguration(proxyBeanMethods = false)
    @EnableTransactionManagement
    static class SystemTestConfig {
        @Bean
        Connection connection() throws Exception {
            Connection connection = mock(Connection.class);
            when(connection.getAutoCommit()).thenReturn(true);
            return connection;
        }

        @Bean
        PlatformTransactionManager transactionManager(Connection connection) throws Exception {
            DataSource source = mock(DataSource.class);
            when(source.getConnection()).thenReturn(connection);
            return new DataSourceTransactionManager(source);
        }

        @Bean
        JdbcTemplate transactionJdbc() { return mock(JdbcTemplate.class); }

        @Bean
        TimeProvider transactionTime() {
            TimeProvider provider = mock(TimeProvider.class);
            when(provider.now()).thenReturn(NOW);
            return provider;
        }

        @Bean
        SystemMessageService systems(JdbcTemplate jdbc, TimeProvider time, ApplicationEventPublisher publisher) {
            return new SystemMessageService(jdbc, time, publisher);
        }

        @Bean
        CommittedMessages committedMessages() { return new CommittedMessages(); }
    }

    static class CommittedMessages {
        final List<ChatMessage> messages = new ArrayList<>();

        @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
        public void receive(SystemMessageCreated event) { messages.add(event.message()); }
    }
}
