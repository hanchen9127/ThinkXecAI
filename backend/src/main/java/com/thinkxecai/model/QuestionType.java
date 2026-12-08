package com.thinkxecai.model;

/** The kinds of question an evaluation case asks (ADR 077), as eval_case.question_type stores them. */
public enum QuestionType {
    SIMPLE_RETRIEVAL, MULTI_DOCUMENT, MULTI_HOP, TEMPORAL_VERSIONED, TOOL_USE_DIAGNOSTIC, MULTI_SOURCE
}
