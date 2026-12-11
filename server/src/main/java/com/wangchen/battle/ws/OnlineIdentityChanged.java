package com.wangchen.battle.ws;

/** Login replacement and logout invalidate existing sockets immediately. */
public record OnlineIdentityChanged(long userId) {}
