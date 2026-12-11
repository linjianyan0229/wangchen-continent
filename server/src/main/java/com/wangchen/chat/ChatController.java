package com.wangchen.chat;

import com.wangchen.common.ApiResponse;
import com.wangchen.common.BusinessException;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/chat")
public class ChatController {
    private final ChatService chats;

    public ChatController(ChatService chats) { this.chats = chats; }

    @GetMapping("/history")
    public ApiResponse<List<ChatMessage>> history(
            @RequestParam(name = "channel", required = false) String channel,
            @RequestParam(name = "limit", required = false) String limit,
            @RequestParam(name = "beforeId", required = false) String beforeId) {
        return ApiResponse.ok(chats.history(channel == null ? "WORLD" : channel,
                parseLimit(limit), parseBeforeId(beforeId)));
    }

    private static int parseLimit(String supplied) {
        if (supplied == null) return 50;
        if (!supplied.matches("[1-9][0-9]{0,2}")) throw invalidLimit();
        int limit = Integer.parseInt(supplied);
        if (limit > 100) throw invalidLimit();
        return limit;
    }

    private static Long parseBeforeId(String supplied) {
        if (supplied == null) return null;
        if (!supplied.matches("[1-9][0-9]{0,18}")) throw invalidCursor();
        try {
            return Long.parseLong(supplied);
        } catch (NumberFormatException error) {
            throw invalidCursor();
        }
    }

    private static BusinessException invalidLimit() {
        return new BusinessException(40000, "历史消息条数须为 1 至 100 的整数");
    }

    private static BusinessException invalidCursor() {
        return new BusinessException(40000, "历史消息游标须为有效正整数");
    }
}
