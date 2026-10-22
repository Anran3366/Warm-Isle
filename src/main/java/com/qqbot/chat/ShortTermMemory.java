package com.qqbot.chat;

import org.springframework.stereotype.Component;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 短期记忆：每个用户保留最近若干条对话，进程内存储。
 * M2 会接入 SQLite 做长期记忆，这里只负责「最近 20 轮不串」。
 */
@Component
public class ShortTermMemory {

    /** 每个用户最多保留的消息条数（一问一答算 2 条） */
    private static final int MAX_MESSAGES = 40;

    private final Map<Long, Deque<ChatMessage>> store = new ConcurrentHashMap<>();

    public void add(long userId, String role, String content) {
        Deque<ChatMessage> deque = store.computeIfAbsent(userId, k -> new ArrayDeque<>());
        synchronized (deque) {
            deque.addLast(new ChatMessage(role, content));
            while (deque.size() > MAX_MESSAGES) {
                deque.removeFirst();
            }
        }
    }

    public List<ChatMessage> history(long userId) {
        Deque<ChatMessage> deque = store.get(userId);
        if (deque == null) {
            return List.of();
        }
        synchronized (deque) {
            return new ArrayList<>(deque);
        }
    }

    public void clear(long userId) {
        store.remove(userId);
    }

    public int users() {
        return store.size();
    }
}
