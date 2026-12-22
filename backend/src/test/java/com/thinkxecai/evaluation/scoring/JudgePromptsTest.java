package com.thinkxecai.evaluation.scoring;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;

import static org.assertj.core.api.Assertions.assertThat;

/** The prompts' text is pinned to their version: changing a prompt fails here until the version is raised. */
class JudgePromptsTest {

    @Test
    void thePromptsAreTheOnesOfTheirVersion() throws Exception {
        MessageDigest sha = MessageDigest.getInstance("SHA-256");
        String hash = HexFormat.of().formatHex(sha.digest(String.join("\n\u0000\n", JudgePrompts.all())
                .getBytes(StandardCharsets.UTF_8)));

        assertThat(JudgePrompts.VERSION + " " + hash)
                .isEqualTo("1 7e570ceb7474e9f5955cb61dd096a4abdb7e97dc059ec3d781fac24b9ea26a6c");
    }

    @Test
    void theRetryIsAppendedAsItsOwnSentence() {
        assertThat(JudgePrompts.RETRY).startsWith(" Your last reply").doesNotEndWith("\n");
        assertThat(JudgePrompts.STATEMENTS).doesNotEndWith("\n").doesNotEndWith(" ");
    }

}
