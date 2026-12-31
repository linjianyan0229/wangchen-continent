package com.wangchen.battle;

import java.util.Map;

/** Maps persisted avatar codes to independently named public portrait assets. */
public final class AvatarAssets {
    private static final Map<String, String> PORTRAITS = Map.of(
            "actor_cultivator_cyan", "青衫剑修.png",
            "actor_cultivator_white", "白衣剑修.png",
            "actor_cultivator_elder", "墨袍道长.png");

    private AvatarAssets() {}

    public static String portraitPath(String avatarCode) {
        return "actors/" + PORTRAITS.getOrDefault(avatarCode, "青衫剑修.png");
    }
}
