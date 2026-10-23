package com.qqbot.expression;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.qqbot.llm.DeepSeekClient;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class QzoneAudienceDeciderTest {

    private QzoneAudienceDecider decider(String mode) {
        ExpressionConfig config = mock(ExpressionConfig.class);
        when(config.audienceMode()).thenReturn(mode);
        when(config.publicUgcRight()).thenReturn(4);
        DeepSeekClient llm = mock(DeepSeekClient.class);
        when(llm.chat(any(), anyDouble(), anyInt())).thenThrow(new IllegalStateException("no key"));
        return new QzoneAudienceDecider(config, llm, new ObjectMapper());
    }

    @Test
    void personalContentTargetsTheUser() {
        var decision = decider("auto").decide("今天和你聊天很开心", 123456L, true, "开心");
        assertThat(decision.audience()).isEqualTo(QzoneAudienceDecider.QzoneAudience.TARGETED);
        assertThat(decision.ugcRight()).isEqualTo(16);
        assertThat(decision.targetUins()).containsExactly(123456L);
    }

    @Test
    void genericContentIsPublic() {
        var decision = decider("auto").decide("今天路过一家咖啡店，味道不错", 123456L, true, "平静");
        assertThat(decision.audience()).isEqualTo(QzoneAudienceDecider.QzoneAudience.PUBLIC);
        assertThat(decision.ugcRight()).isEqualTo(4);
        assertThat(decision.targetUins()).isEmpty();
    }

    @Test
    void lowMoodAndPersonalContentFallsBackToPrivateWithoutTarget() {
        var decision = decider("auto").decide("有点难过，今天不想说话", 0L, false, "低落");
        assertThat(decision.audience()).isEqualTo(QzoneAudienceDecider.QzoneAudience.PRIVATE);
        assertThat(decision.ugcRight()).isEqualTo(64);
    }

    @Test
    void explicitPublicModeOverridesModel() {
        var decision = decider("public").decide("今天和你聊天很开心", 123456L, true, "开心");
        assertThat(decision.audience()).isEqualTo(QzoneAudienceDecider.QzoneAudience.PUBLIC);
        assertThat(decision.targetUins()).isEmpty();
    }
}
