package com.qqbot.llm;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;

/** 固定规则回归：能力边界那段不能被删回去 */
class PromptRulesTest {

    @Test
    void statesCapabilitiesInsteadOfDenyingThem() {
        String rules = PromptBuilder.staticRules();
        assertTrue(rules.contains("该用就用"), "应正向说明会发语音/表情包、能看图");
        assertTrue(rules.contains("会发语音条"));
        assertTrue(rules.contains("看得懂"));
        assertTrue(rules.contains("不许说「我发不出来」"), "应把「发不出来」列为禁止说法");
    }
}
