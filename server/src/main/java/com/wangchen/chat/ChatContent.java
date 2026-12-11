package com.wangchen.chat;

import com.wangchen.common.BusinessException;

final class ChatContent {
    private static final int MAX_CODE_POINTS = 500;
    private static final int MAX_RAW_UTF16_LENGTH = 4096;

    private ChatContent() { }

    static String validate(String supplied) {
        if (supplied == null || supplied.length() > MAX_RAW_UTF16_LENGTH) {
            throw invalid();
        }
        // Validate before trimming: otherwise leading/trailing NUL or other controls disappear.
        if (supplied.codePoints().anyMatch(codePoint -> Character.isISOControl(codePoint)
                || Character.getType(codePoint) == Character.SURROGATE)) {
            throw new BusinessException(40000, "聊天内容不能包含控制字符或无效 Unicode 字符");
        }
        String content = supplied.trim();
        if (content.isBlank() || content.length() > MAX_CODE_POINTS * 2
                || content.codePointCount(0, content.length()) > MAX_CODE_POINTS) {
            throw invalid();
        }
        return content;
    }

    private static BusinessException invalid() {
        return new BusinessException(40000, "聊天内容须为 1 至 500 个字符");
    }
}
