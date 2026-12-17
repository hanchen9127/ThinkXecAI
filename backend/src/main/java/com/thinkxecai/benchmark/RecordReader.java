package com.thinkxecai.benchmark;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.thinkxecai.benchmark.RecordTable.Column;
import com.thinkxecai.benchmark.RecordTable.Type;
import com.thinkxecai.exception.BizException;
import org.sqlite.SQLiteConnection;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import java.util.stream.Collectors;

/**
 * Reads the records of a release, only the columns {@link RecordTables} names, as values PostgreSQL can store. The
 * SQLite file is opened in memory from the bytes whose hash was checked, so the file is not read again and nothing is
 * written beside it. A record that does not fit is refused naming the kind of record, its number and the column, never
 * its value.
 */
final class RecordReader implements AutoCloseable {

    private static final ObjectMapper JSON = new ObjectMapper();

    private final RecordFiles files;
    private final Connection sqlite;

    RecordReader(RecordFiles files) {
        this.files = files;
        try {
            this.sqlite = DriverManager.getConnection("jdbc:sqlite::memory:");
            sqlite.unwrap(SQLiteConnection.class).deserialize("main", files.sqlite());
        } catch (SQLException e) {
            throw new IllegalStateException("The release's SQLite file could not be opened", e);
        }
    }

    /** Gives each record of {@code table}, in the release's order, as one value per column. */
    void read(RecordTable table, Consumer<Object[]> record) {
        if (table.isRuntime()) {
            readRuntime(table, record);
        } else {
            readSqlite(table, record);
        }
    }

    private void readSqlite(RecordTable table, Consumer<Object[]> record) {
        List<Column> columns = table.columns();
        try (Statement statement = sqlite.createStatement()) {
            checkColumns(table, statement);
            String names = columns.stream().map(column -> '"' + column.field() + '"').collect(Collectors.joining(", "));
            try (ResultSet rows = statement.executeQuery("SELECT " + names + " FROM \"" + table.source() + '"')) {
                for (int number = 1; rows.next(); number++) {
                    Object[] values = new Object[columns.size()];
                    for (int i = 0; i < values.length; i++) {
                        values[i] = value(table, number, columns.get(i), rows.getObject(i + 1));
                    }
                    record.accept(values);
                }
            }
        } catch (SQLException e) {
            throw new IllegalStateException("The release's table " + table.source() + " could not be read", e);
        }
    }

    /** Checked by name before the query: SQLite reads a quoted name it does not know as a text value. */
    private static void checkColumns(RecordTable table, Statement statement) throws SQLException {
        Set<String> present = new HashSet<>();
        try (ResultSet info = statement.executeQuery("PRAGMA table_info(\"" + table.source() + "\")")) {
            while (info.next()) {
                present.add(info.getString("name"));
            }
        }
        if (present.isEmpty()) {
            throw new BizException(400, "the release has no table " + table.source());
        }
        for (Column column : table.columns()) {
            if (!present.contains(column.field())) {
                throw new BizException(400, "the release's table " + table.source() + " has no column " + column.field());
            }
        }
    }

    private void readRuntime(RecordTable table, Consumer<Object[]> record) {
        List<Column> columns = table.columns();
        byte[] content = files.runtime().get(table.source());
        try (BufferedReader lines = new BufferedReader(
                new InputStreamReader(new ByteArrayInputStream(content), StandardCharsets.UTF_8))) {
            int number = 0;
            for (String line = lines.readLine(); line != null; line = lines.readLine()) {
                if (line.isBlank()) {
                    continue;
                }
                number++;
                JsonNode node = parse(table, number, line);
                Object[] values = new Object[columns.size()];
                for (int i = 0; i < values.length; i++) {
                    Column column = columns.get(i);
                    if (!node.has(column.field())) {
                        throw refused(table, number, "has no " + column.field());
                    }
                    values[i] = value(table, number, column, plain(column, node.get(column.field())));
                }
                record.accept(values);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static JsonNode parse(RecordTable table, int number, String line) {
        try {
            JsonNode node = JSON.readTree(line);
            if (node.isObject()) {
                return node;
            }
        } catch (JsonProcessingException e) {
            // Refused below, like a line that is JSON but no record.
        }
        throw refused(table, number, "is not a JSON object");
    }

    /** A JSON value as SQLite would give it: text, a whole number, or JSON text; anything else stays as it is. */
    private static Object plain(Column column, JsonNode field) {
        if (field.isNull()) {
            return null;
        }
        if (column.type() == Type.JSON) {
            return field.toString();
        }
        if (field.isTextual()) {
            return field.textValue();
        }
        return field.canConvertToLong() && field.isIntegralNumber() ? (Object) field.longValue() : field;
    }

    /** The value as PostgreSQL takes it. SQLite does not hold a column to its type, so each value is checked. */
    private static Object value(RecordTable table, int number, Column column, Object raw) {
        if (raw == null) {
            if (column.optional()) {
                return null;
            }
            throw refused(table, number, "has no " + column.field());
        }
        Object value = switch (column.type()) {
            case TEXT -> raw instanceof String ? raw : null;
            case NUMBER -> wholeNumber(raw);
            case FLAG -> flag(wholeNumber(raw));
            case TIME -> raw instanceof String text ? time(text) : null;
            case JSON -> raw instanceof String text && isJson(text) ? text : null;
        };
        if (value == null) {
            throw refused(table, number, column.field() + " is not " + column.type().meaning);
        }
        return value;
    }

    private static Long wholeNumber(Object raw) {
        return raw instanceof Integer || raw instanceof Long ? ((Number) raw).longValue() : null;
    }

    /** SQLite has no true and false, only 1 and 0. */
    private static Boolean flag(Long number) {
        return number == null || number < 0 || number > 1 ? null : number == 1;
    }

    private static OffsetDateTime time(String text) {
        try {
            return OffsetDateTime.parse(text).withOffsetSameInstant(ZoneOffset.UTC);
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    private static boolean isJson(String text) {
        try {
            return !JSON.readTree(text).isMissingNode();
        } catch (JsonProcessingException e) {
            return false;
        }
    }

    private static BizException refused(RecordTable table, int number, String problem) {
        return new BizException(400, table.name() + " record " + number + ": " + problem);
    }

    @Override
    public void close() {
        try {
            sqlite.close();
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
    }
}
