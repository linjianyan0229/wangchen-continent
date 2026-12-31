package com.wangchen.alchemy;

import com.wangchen.common.BusinessException;

enum AlchemyRank {
    NONE("丹道初识", 0, 0, 0, 0),
    JUNIOR_ALCHEMIST("初级炼丹师", 1, 0, 0, 0),
    INTERMEDIATE_ALCHEMIST("中级炼丹师", 5, 5, 4, 15),
    SENIOR_ALCHEMIST("高级炼丹师", 10, 10, 8, 25),
    MASTER_ALCHEMIST("丹道宗师", 12, 14, 12, 32),
    GRANDMASTER_ALCHEMIST("丹圣", 14, 18, 16, 40);

    final String title;
    final int realm, success, crit, discount;

    AlchemyRank(String title, int realm, int success, int crit, int discount) {
        this.title = title;
        this.realm = realm;
        this.success = success;
        this.crit = crit;
        this.discount = discount;
    }

    AlchemyRank next() {
        return this == GRANDMASTER_ALCHEMIST ? null : values()[ordinal() + 1];
    }

    AlchemyRank exam(String requested, int realmOrder) {
        var target = next();
        if (target == null) throw new BusinessException(409, "已是丹圣");
        if (requested != null && !target.name().equals(requested))
            throw new BusinessException(409, "请依次报考，当前可报考" + target.title);
        if (realmOrder < target.realm)
            throw new BusinessException(403, "境界不足，暂不能参加" + target.title + "考核");
        return target;
    }

    int fee(int base) {
        return Math.max(1, (int) Math.round(base * (100 - discount) / 100.0));
    }

    int chance(int base, int vein) {
        return Math.min(98, base + vein * 2 + success);
    }

    int critical(int base) {
        return Math.min(100, base + crit);
    }
}
