package com.thinkxecai.rag.retrieval;

import java.time.LocalDate;
import java.util.List;

/**
 * What a retrieved section's document says about itself in its front matter, for the trace (ADR 091): the fields
 * a {@link MetadataFilter} can filter on. Each is null or empty where the document does not have it.
 *
 * @param apiVersions the versions the document lists, or the one value {@code all_supported}
 */
public record DocumentMetadata(String docType, LocalDate effectiveFrom, LocalDate effectiveTo,
                               List<String> apiVersions, List<String> errorCodes) {

    public DocumentMetadata {
        apiVersions = apiVersions == null ? List.of() : List.copyOf(apiVersions);
        errorCodes = errorCodes == null ? List.of() : List.copyOf(errorCodes);
    }

    /** The metadata, or null when the document has none of the fields. */
    static DocumentMetadata orNull(String docType, LocalDate effectiveFrom, LocalDate effectiveTo,
                                   String[] apiVersions, String[] errorCodes) {
        DocumentMetadata metadata = new DocumentMetadata(docType, effectiveFrom, effectiveTo,
                apiVersions == null ? null : List.of(apiVersions), errorCodes == null ? null : List.of(errorCodes));
        return metadata.equals(new DocumentMetadata(null, null, null, null, null)) ? null : metadata;
    }

}
