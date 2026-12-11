package com.wangchen.battle.ws;

record WsIdentity(String token, long userId, long playerId) {
    static final String ATTRIBUTE = WsIdentity.class.getName();

    @Override
    public String toString() {
        return "WsIdentity[userId=" + userId + ", playerId=" + playerId + "]";
    }
}
