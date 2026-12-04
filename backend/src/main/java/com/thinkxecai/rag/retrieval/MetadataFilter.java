package com.thinkxecai.rag.retrieval;

import com.fasterxml.jackson.annotation.JsonIgnore;

import java.time.LocalDate;
import java.util.List;

/**
 * Which sections a retrieval may return by their document's front matter (ADR 075); every part is optional (null
 * or empty means no condition), and a section is returned only when its document meets every part that is set.
 * A document without front matter has none of the keys: it meets the date and the API version, never the types
 * or the error codes. The fixed pipelines pass {@link #NONE}.
 *
 * @param effectiveAt a date the document must be in force on: {@code effective_from} on or before it (or none),
 *                    {@code effective_to} after it (or none); the end date itself is not included
 * @param apiVersion  an API version the document must cover: listed in {@code api_versions}, or
 *                    {@code all_supported}, or no {@code api_versions} at all
 * @param docTypes    document types to keep: the document's {@code doc_type} must be one of them
 * @param errorCodes  error codes: the document's {@code error_codes} must list any one of them
 */
public record MetadataFilter(LocalDate effectiveAt, String apiVersion, List<String> docTypes,
                             List<String> errorCodes) {

    public static final MetadataFilter NONE = new MetadataFilter(null, null, List.of(), List.of());

    public MetadataFilter {
        docTypes = docTypes == null ? List.of() : List.copyOf(docTypes);
        errorCodes = errorCodes == null ? List.of() : List.copyOf(errorCodes);
    }

    /** Not a field: kept out of the filter's JSON in the retrieval log. */
    @JsonIgnore
    public boolean isEmpty() {
        return effectiveAt == null && apiVersion == null && docTypes.isEmpty() && errorCodes.isEmpty();
    }

}
