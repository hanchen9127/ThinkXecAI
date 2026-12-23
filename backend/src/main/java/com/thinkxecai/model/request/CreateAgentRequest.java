package com.thinkxecai.model.request;

import com.thinkxecai.model.ChatModelNames;
import com.thinkxecai.model.ChatOptionsInput;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.List;
import java.util.UUID;

/** Omitted lists default to empty and omitted chatOptions fields to {@link com.thinkxecai.model.ChatOptions#defaults()}. */
@Data
public class CreateAgentRequest {

    @NotBlank
    @Size(max = RequestLimits.NAME)
    private String name;
    @Size(max = RequestLimits.DESCRIPTION)
    private String description;
    @Size(max = RequestLimits.TEXT)
    private String systemPrompt;
    @NotNull
    @Pattern(regexp = ChatModelNames.PATTERN, message = ChatModelNames.PATTERN_MESSAGE)
    @Schema(allowableValues = {ChatModelNames.DEEPSEEK_FLASH, ChatModelNames.GEMINI_FLASH, ChatModelNames.QWEN_FLASH})
    private String model;
    /** A registered RAG mode name, matched exactly (checked by the service); omitted takes the column default (ADR 071). */
    @Size(max = RequestLimits.NAME)
    private String ragMode;
    /** Each name must be an optional tool (checked by the service); duplicates are dropped. */
    @Size(max = RequestLimits.LIST)
    private List<@NotNull @Size(max = RequestLimits.NAME) String> allowedTools;
    /** Each name must be a registered data tool pack (checked by the service); duplicates are dropped. */
    @Size(max = RequestLimits.LIST)
    private List<@NotNull @Size(max = RequestLimits.NAME) String> allowedToolPacks;
    /** Each id must refer to an existing knowledge base (checked by the service). */
    @Size(max = RequestLimits.LIST)
    private List<@NotNull UUID> allowedKbs;
    @Valid
    private ChatOptionsInput chatOptions;

}
