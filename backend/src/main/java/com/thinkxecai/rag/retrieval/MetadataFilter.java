package com.thinkxecai.rag.retrieval;

import com.fasterxml.jackson.annotation.JsonIgnore;

import java.time.LocalDate;
import java.util.List;

/**
 * Which sections a retrieval may return by their document's metadata; every part is optional (null or
 * empty means no condition). Front matter brings the fields these parts filter on (roadmap step 6); until
 * then a retriever refuses any filter but {@link #NONE}, so no caller can believe a filter was applied.
 *
 * @param effectiveAt a date the document must be in force on
 * @param apiVersion  an API version the document must cover
 * @param docTypes    document types to keep
 * @param errorCodes  error codes the document must mention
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
