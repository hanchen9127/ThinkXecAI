package com.thinkxecai.agent.model;

import org.springframework.ai.chat.client.ChatClient;

import java.util.Map;

/**
 * The chat clients a model streams through when they differ from its plain client (ADR 103): Gemini's SDK timeout
 * covers a whole call, which would cut a long streamed answer, and its retry would run beside {@link ModelStream}'s,
 * so Gemini streams through a client of its own. DeepSeek and Qwen stream through their plain client. Not a
 * {@link ChatClient} bean, so the registry's set of clients stays one per model name.
 */
public record StreamingChatClients(Map<String, ChatClient> byModel) {

    public StreamingChatClients {
        byModel = Map.copyOf(byModel);
    }

}
