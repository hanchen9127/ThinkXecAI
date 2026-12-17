package com.thinkxecai.benchmark;

import java.util.Map;

/**
 * A release's record files as they were when their hashes were checked: the SQLite file's bytes, and each JSON Lines
 * file's by its path.
 */
public record RecordFiles(byte[] sqlite, Map<String, byte[]> runtime) {
}
