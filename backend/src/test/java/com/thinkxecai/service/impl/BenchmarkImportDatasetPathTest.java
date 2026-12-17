package com.thinkxecai.service.impl;

import com.thinkxecai.exception.BizException;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Scenarios "No dataset path is configured" and "The path is not a directory". The service has no executor, importer,
 * or mappers here: a refusal that reached any of them would fail with a NullPointerException, so passing proves
 * nothing was created.
 */
class BenchmarkImportDatasetPathTest {

    @TempDir
    private Path temp;

    @ParameterizedTest
    @ValueSource(strings = {"", "   "})
    void anUnsetPathIsRefusedNamingTheVariable(String path) {
        assertRefused(path, "THINKXECAI_DATASET_PATH is not set; set it to the folder of a benchmark release.");
    }

    @Test
    void aPathThatDoesNotExistIsRefusedNamingTheVariableNotThePath() {
        String missing = temp.resolve("no-such-folder").toString();

        assertRefused(missing, "THINKXECAI_DATASET_PATH does not name a folder this backend can read.");
    }

    @Test
    void aFileIsNotAFolder() throws IOException {
        Path file = Files.writeString(temp.resolve("release.json"), "{}");

        assertRefused(file.toString(), "THINKXECAI_DATASET_PATH does not name a folder this backend can read.");
    }

    private static void assertRefused(String path, String message) {
        BenchmarkImportFacadeServiceImpl service =
                new BenchmarkImportFacadeServiceImpl(path, null, null, null, null, null, null, null);

        assertThatThrownBy(service::startImport)
                .isInstanceOfSatisfying(BizException.class, e -> assertThat(e.getCode()).isEqualTo(400))
                .hasMessage(message);
    }
}
