package com.qqbot.chat;

import com.qqbot.memory.MessageStore;
import org.springframework.stereotype.Service;

/**
 * 熟悉度：按聊天总量和认识天数给一个「关系阶段」，注入提示词影响语气。
 */
@Service
public class FamiliarityService {

    private final MessageStore messages;

    public FamiliarityService(MessageStore messages) {
        this.messages = messages;
    }

    /** 给提示词用的一句话 */
    public String hint(long qqId) {
        int count = messages.countUser(qqId);
        int days = messages.daysSinceFirst(qqId);
        if (count <= 10 || days == 0) {
            return "关系阶段：刚认识。语气客气一点，别太自来熟，不随便开玩笑。";
        }
        if (count < 60 || days <= 3) {
            return "关系阶段：聊过几次。可以放松一点，开始有一点玩笑，但不要过分亲昵。";
        }
        if (count < 300 || days <= 14) {
            return "关系阶段：比较熟。可以互怼、起外号、说话更短更直接，不用每句都客气。";
        }
        return "关系阶段：很熟。说话随意，会拆台、会怼人、也会直接关心；不用解释太多。";
    }
}
