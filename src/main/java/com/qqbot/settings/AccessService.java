package com.qqbot.settings;

import com.qqbot.memory.SettingStore;
import org.springframework.stereotype.Service;

/**
 * 试运行「一键放通」：打开后自动通过好友申请，并且任何好友都能直接聊天（不看白名单）。
 * 按机器人账号独立保存。
 */
@Service
public class AccessService {

    private static final String KEY = "access.open";

    private final SettingStore settings;

    public AccessService(SettingStore settings) {
        this.settings = settings;
    }

    public boolean open() {
        return Boolean.parseBoolean(settings.get(KEY, "false"));
    }

    public void setOpen(boolean open) {
        settings.set(KEY, String.valueOf(open));
    }
}
