package com.qqbot.api;

import com.qqbot.config.BotProperties;
import com.qqbot.memory.MessageStore;
import org.springframework.stereotype.Component;

import java.util.List;

/** 单人机器人：大部分接口不传 qqId，统一解析成「当前主人」 */
@Component
public class UserResolver {

    private final BotProperties props;
    private final MessageStore messages;

    public UserResolver(BotProperties props, MessageStore messages) {
        this.props = props;
        this.messages = messages;
    }

    public long resolve(Long qqId) {
        if (qqId != null && qqId > 0) {
            return qqId;
        }
        List<Long> whitelist = props.getWhitelist();
        if (whitelist != null && !whitelist.isEmpty()) {
            return whitelist.get(0);
        }
        List<Long> users = messages.users();
        return users.isEmpty() ? 0L : users.get(0);
    }
}
