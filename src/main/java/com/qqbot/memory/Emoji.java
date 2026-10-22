package com.qqbot.memory;

/** 表情包素材 */
public record Emoji(long id, String path, String emoTags, String sceneTags, boolean enabled, String createdAt) {
}
