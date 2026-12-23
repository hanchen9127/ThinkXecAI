package com.thinkxecai.evaluation.conversation;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class UserKeywordsTest {

    @TempDir
    Path dir;

    @Test
    void aFileOfCategoriesAndAFallbackIsReadWithItsKeywordsInLowerCase() throws IOException {
        UserKeywords keywords = UserKeywords.read(write("""
                {"categories": {"account": ["Account", "acct"]}, "fallback": "No more."}"""));

        assertThat(keywords.categories()).containsOnlyKeys("account");
        assertThat(keywords.categories().get("account")).isEqualTo(List.of("account", "acct"));
        assertThat(keywords.fallback()).isEqualTo("No more.");
    }

    @Test
    void aFileThatCannotBeUsedIsRefusedWithWhy() throws IOException {
        assertThatThrownBy(() -> UserKeywords.read(dir.resolve("missing.json")))
                .hasMessage("the file cannot be read");
        assertThatThrownBy(() -> UserKeywords.read(write("not json")))
                .hasMessage("the file is not JSON");
        assertThatThrownBy(() -> UserKeywords.read(write("{\"categories\": {}, \"fallback\": \"x\"}")))
                .hasMessage("it has no categories");
        assertThatThrownBy(() -> UserKeywords.read(write("{\"categories\": {\"a\": []}, \"fallback\": \"x\"}")))
                .hasMessage("a has no keywords");
        assertThatThrownBy(() -> UserKeywords.read(write("{\"categories\": {\"a\": {\"x\": \"k\"}}, \"fallback\": \"x\"}")))
                .hasMessage("a has no keywords");
        assertThatThrownBy(() -> UserKeywords.read(write("{\"categories\": {\"a\": [1]}, \"fallback\": \"x\"}")))
                .hasMessage("a keyword of a is not text");
        assertThatThrownBy(() -> UserKeywords.read(write("{\"categories\": {\"a\": [\"k\"]}, \"fallback\": \" \"}")))
                .hasMessage("it has no fallback reply");
    }

    private Path write(String text) throws IOException {
        Path file = Files.createTempFile(dir, "keywords", ".json");
        Files.writeString(file, text);
        return file;
    }

}
