package com.thinkxecai.agent.model;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Markers of tool calls written as text (ADR 106). */
class ToolCallMarkupTest {

    private final ToolCallMarkup markup = new ToolCallMarkup(Arrays.asList("<|a|>", " ", null, "[[call"));

    @Test
    void findsAnyMarkerAndIgnoresBlankOnes() {
        assertThat(markup.foundIn("Let me look. <|a|> invoke")).isTrue();
        assertThat(markup.foundIn("x [[call y")).isTrue();
        assertThat(markup.foundIn("A plain answer with spaces.")).isFalse();
        assertThat(markup.foundIn(null)).isFalse();
    }

    @Test
    void cutsAtTheFirstMarkerOfAny() {
        assertThat(markup.cut("Text [[call then <|a|>")).isEqualTo("Text ");
        assertThat(markup.cut("Text <|a|> then [[call")).isEqualTo("Text ");
        assertThat(markup.cut("No marker here.")).isEqualTo("No marker here.");
    }

    @Test
    void readsTheSettingAsAList() {
        MockEnvironment environment = new MockEnvironment()
                .withProperty(ToolCallMarkup.MARKERS + "[0]", "<|a|>")
                .withProperty(ToolCallMarkup.MARKERS + "[1]", "[[call");

        ToolCallMarkup fromSetting = new ToolCallMarkup(environment);

        assertThat(fromSetting.foundIn("[[call")).isTrue();
        assertThat(fromSetting.foundIn("<|a|>")).isTrue();
    }

    @Test
    void noSettingChecksNothing() {
        ToolCallMarkup none = new ToolCallMarkup(new MockEnvironment());

        assertThat(none.foundIn("<|a|> [[call")).isFalse();
        assertThat(none.cut("<|a|>")).isEqualTo("<|a|>");
    }

    @Test
    void anEmptyListChecksNothing() {
        assertThat(new ToolCallMarkup(List.of()).foundIn("anything")).isFalse();
    }
}
