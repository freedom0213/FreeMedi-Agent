package com.mediflow.agent.knowledge.ingest;

/** A document validation failure that the administrator can correct before importing again. */
public final class KnowledgeImportValidationException extends IllegalArgumentException {
    public KnowledgeImportValidationException(String message) {
        super(message);
    }

    public KnowledgeImportValidationException(String message, Throwable cause) {
        super(message, cause);
    }
}
