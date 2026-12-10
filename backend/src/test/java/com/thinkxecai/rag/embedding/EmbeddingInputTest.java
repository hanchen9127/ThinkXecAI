package com.thinkxecai.rag.embedding;

import org.junit.jupiter.api.Test;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.env.PropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.ClassPathResource;

import java.io.IOException;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The text embedded for a chunk under each input, and the setting that chooses it (ADR 081). */
class EmbeddingInputTest {

    private static final List<String> PATH = List.of("Guide", "Install", "Linux");

    @Test
    void titleIsTheTitleAlone() {
        assertThat(EmbeddingInput.TITLE.text("Linux", PATH, "Use the package.")).isEqualTo("Linux");
    }

    // Scenario: Title and content
    @Test
    void titleContentIsTheTitleABlankLineAndTheContent() {
        assertThat(EmbeddingInput.TITLE_CONTENT.text("Install", List.of("Install"), "Run the installer."))
                .isEqualTo("Install\n\nRun the installer.");
    }

    // Scenario: Heading path and content
    @Test
    void pathContentJoinsThePathThenABlankLineAndTheContent() {
        assertThat(EmbeddingInput.PATH_CONTENT.text("Linux", PATH, "Use the package."))
                .isEqualTo("Guide > Install > Linux\n\nUse the package.");
    }

    // Scenario: A chunk without a heading path
    @Test
    void aChunkWithoutAHeadingPathUsesItsTitleAsThePath() {
        assertThat(EmbeddingInput.PATH_CONTENT.text("Usage", null, "Use it.")).isEqualTo("Usage\n\nUse it.");
        assertThat(EmbeddingInput.PATH_CONTENT.text("Usage", List.of(), "Use it.")).isEqualTo("Usage\n\nUse it.");
    }

    @Test
    void anEmptyContentKeepsTheBlankLine() {
        assertThat(EmbeddingInput.TITLE_CONTENT.text("Intro", List.of("Intro"), "")).isEqualTo("Intro\n\n");
    }

    @Test
    void eachInputIsFoundByItsConfiguredName() {
        assertThat(EmbeddingInput.fromConfigName("title")).isEqualTo(EmbeddingInput.TITLE);
        assertThat(EmbeddingInput.fromConfigName("title-content")).isEqualTo(EmbeddingInput.TITLE_CONTENT);
        assertThat(EmbeddingInput.fromConfigName("path-content")).isEqualTo(EmbeddingInput.PATH_CONTENT);
    }

    @Test
    void anotherNameIsUnknown() {
        assertThatThrownBy(() -> EmbeddingInput.fromConfigName("TITLE_CONTENT"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("unknown embedding input TITLE_CONTENT; use one of title, title-content, path-content");
    }

    /** Read from the file itself: the environment of a local run may set THINKXECAI_EMBEDDING_INPUT. */
    @Test
    void theDefaultIsPathContentUnlessTheEnvironmentSetsIt() throws IOException {
        PropertySource<?> yaml = new YamlPropertySourceLoader()
                .load("application", new ClassPathResource("application.yaml")).get(0);

        assertThat(yaml.getProperty("thinkxecai.embedding.input").toString())
                .isEqualTo("${THINKXECAI_EMBEDDING_INPUT:path-content}");
    }

    @Test
    void aConfiguredInputIsBound() {
        new ApplicationContextRunner()
                .withUserConfiguration(EmbeddingProperties.Binding.class)
                .withPropertyValues("thinkxecai.embedding.input=path-content")
                .run(context -> assertThat(context.getBean(EmbeddingProperties.class).embeddingInput())
                        .isEqualTo(EmbeddingInput.PATH_CONTENT));
    }

    // Scenario: An unknown input stops the backend
    @Test
    void anUnknownInputStopsStartupNamingTheSetting() {
        new ApplicationContextRunner()
                .withUserConfiguration(EmbeddingProperties.Binding.class)
                .withPropertyValues("thinkxecai.embedding.input=content")
                .run(context -> assertThat(context).hasFailed().getFailure()
                        .hasStackTraceContaining("thinkxecai.embedding.input: unknown embedding input content"));
    }

    /** Without the machine's environment, which may set THINKXECAI_EMBEDDING_INPUT. */
    @Test
    void aMissingInputStopsStartup() {
        new ApplicationContextRunner()
                .withInitializer(context -> context.getEnvironment().getPropertySources()
                        .remove(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME))
                .withUserConfiguration(EmbeddingProperties.Binding.class)
                .run(context -> assertThat(context).hasFailed().getFailure()
                        .hasStackTraceContaining("thinkxecai.embedding.input: unknown embedding input null"));
    }

}
