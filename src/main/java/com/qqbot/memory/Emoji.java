package com.qqbot.memory;

/** 表情包素材（description 是给模型看的一句话描述，用于挑选和发送时更准） */
public record Emoji(long id, String path, String emoTags, String sceneTags,
                    String description, boolean enabled, String createdAt) {
}
