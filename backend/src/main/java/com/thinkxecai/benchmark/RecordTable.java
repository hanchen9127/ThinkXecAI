package com.thinkxecai.benchmark;

import java.util.List;

/**
 * One kind of record an import stores (ADR 092): its table in the schema {@code payment_platform}, where the release
 * has it, and the columns taken. Anything in the release that no column here names is not imported.
 *
 * @param name   the table's name, and what a failure calls this kind of record
 * @param source a table of the release's SQLite file, or the path of a JSON Lines file
 */
record RecordTable(String name, String source, List<Column> columns) {

    /** True when the records come from a JSON Lines file, false for the SQLite file. */
    boolean isRuntime() {
        return source.startsWith(RecordTables.RUNTIME);
    }

    /**
     * @param name     the column in PostgreSQL
     * @param field    the column or field in the release, the same as {@code name} unless that would be a poor name
     * @param optional whether a record may have no value here
     */
    record Column(String name, String field, Type type, boolean optional) {

        Column orEmpty() {
            return new Column(name, field, type, true);
        }

        Column from(String sourceField) {
            return new Column(name, sourceField, type, optional);
        }
    }

    enum Type {
        TEXT("text"), TIME("a time with its zone"), NUMBER("a whole number up to 2,147,483,647"),
        AMOUNT("a whole number"), FLAG("true or false"), JSON("JSON");

        /** What a value of this type is, for "… is not …". */
        final String meaning;

        Type(String meaning) {
            this.meaning = meaning;
        }
    }
}
