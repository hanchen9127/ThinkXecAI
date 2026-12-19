package com.thinkxecai.datatool;

import java.util.List;

/**
 * A named group of typed, read-only tools over structured records (ADR 083, 094). Each implementation is a Spring
 * bean, found by {@link DataToolPackRegistry} under its name; an agent lists the packs it may use in
 * {@code allowedToolPacks}, and a run offers their tools only when its RAG mode offers packs. A new pack is one new
 * bean and needs no change to the runtime.
 */
public interface DataToolPack {

    /** Lower case, digits and underscores, unique among packs, for example {@code "payment_platform"}. */
    String name();

    /** What people read for this pack; not blank. */
    String label();

    /** One English line on what the pack reads; not blank. */
    String description();

    /** The pack's tools in the order people see them. */
    List<DataTool> tools();

    /**
     * The case conditions the pack's tools take (ADR 096 §1), in the order the model reads them; none by default.
     * Names are lower camel case, the tools' argument names, and never {@code asOf} or {@code apiVersion}.
     */
    default List<ConditionField> conditionFields() {
        return List.of();
    }

}
