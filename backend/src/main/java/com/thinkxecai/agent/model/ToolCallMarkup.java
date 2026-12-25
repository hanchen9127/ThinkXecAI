package com.thinkxecai.agent.model;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Markers of tool calls a model wrote as text instead of making them (ADR 106), from
 * {@code thinkxecai.chat.tool-call-markers}; blank entries are dropped. The runtime checks a chat reply with no tool
 * calls against them, and a streamed reply's text is shown only up to the first one. No model is named here: a new
 * model's markup is one more entry in the setting.
 */
@Component
public class ToolCallMarkup {

    private final List<String> markers;

    static final String MARKERS = "thinkxecai.chat.tool-call-markers";

    /** Reads the setting as a YAML list, which {@code @Value} cannot bind; none set means no check. */
    @Autowired
    public ToolCallMarkup(Environment environment) {
        this(Binder.get(environment).bind(MARKERS, Bindable.listOf(String.class)).orElse(List.of()));
    }

    public ToolCallMarkup(List<String> markers) {
        this.markers = markers.stream().filter(marker -> marker != null && !marker.isBlank()).toList();
    }

    /** @return whether {@code text} holds any marker */
    public boolean foundIn(String text) {
        return firstAt(text) >= 0;
    }

    /** @return {@code text} up to its first marker, or all of it when it holds none */
    public String cut(String text) {
        int at = firstAt(text);
        return at < 0 ? text : text.substring(0, at);
    }

    private int firstAt(String text) {
        if (text == null) {
            return -1;
        }
        int first = -1;
        for (String marker : markers) {
            int at = text.indexOf(marker);
            if (at >= 0 && (first < 0 || at < first)) {
                first = at;
            }
        }
        return first;
    }
}
