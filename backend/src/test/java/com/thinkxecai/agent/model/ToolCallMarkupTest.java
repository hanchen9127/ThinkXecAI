package com.thinkxecai.agent.model;

import org.junit.jupiter.api.Test;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.ClassPathResource;
import org.springframework.mock.env.MockEnvironment;

import java.io.IOException;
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
    void holdsBackAnEndThatCouldStartAMarker() {
        assertThat(markup.shown("Checking <|")).isEqualTo("Checking ");
        assertThat(markup.shown("Checking [[ca")).isEqualTo("Checking ");
        assertThat(markup.shown("Checking <|a|> invoke")).isEqualTo("Checking ");
        assertThat(markup.shown("If a < b")).isEqualTo("If a < b");
        assertThat(markup.shown("No marker here.")).isEqualTo("No marker here.");
    }

    /**
     * The setting holds DeepSeek's marker as a chat answer stored it during the release's verification (a less-than
     * sign, two full-width vertical bars U+FF5C, DSML and two more) and with one bar on each side, written here by
     * code point so the test does not copy the setting's text.
     */
    @Test
    void theShippedSettingFindsTheMarkerSeenInAStoredAnswer() throws IOException {
        StandardEnvironment env = new StandardEnvironment();
        new YamlPropertySourceLoader().load("application", new ClassPathResource("application.yaml"))
                .forEach(env.getPropertySources()::addLast);

        ToolCallMarkup shipped = new ToolCallMarkup(env);

        assertThat(shipped.foundIn("Let me look. \u003c\uFF5C\uFF5CDSML\uFF5C\uFF5Cinvoke name=\"x\"")).isTrue();
        assertThat(shipped.cut("Let me look. \u003c\uFF5C\uFF5CDSML\uFF5C\uFF5Cinvoke")).isEqualTo("Let me look. ");
        assertThat(shipped.cut("Let me look. \u003c\uFF5CDSML\uFF5Cfunction_calls>")).isEqualTo("Let me look. ");
        assertThat(shipped.foundIn("A plain answer.")).isFalse();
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
