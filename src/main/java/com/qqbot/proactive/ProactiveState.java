package com.qqbot.proactive;

/** 某个用户的主动消息状态 */
public record ProactiveState(long qqId, String lastUserAt, String lastProactiveAt,
                             int unansweredCount, boolean suspended,
                             int grievanceLevel, boolean teaseNext) {
}
