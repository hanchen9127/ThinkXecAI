# ADR 076: Each model reply stores its token usage, and every call sends the agent's temperature and top P

- **Status:** Accepted, 2026-12-05 (amends 015 and 040)

## Context

Version 2 compares retrieval modes on quality and on cost, and cost includes the tokens each run used. The providers report a call's tokens with its response, and the runtime discards them. Model calls, steps, and time can be counted later from the stored messages; tokens cannot, because each provider counts them its own way and a model's thinking is billed but never stored.

An agent's `temperature` and `topP` are saved and range-checked (ADR 015), but no model call sends them (ADR 040), so every run samples at whatever its model client defaults to: Spring AI's default options set a temperature of 1.0 for DeepSeek and 0.7 for Gemini, and Qwen's client sets none, so Qwen uses its provider's default. Two agents that differ only in these settings behave the same, and an agent's settings do not describe how it answers.

Sending them exposes a mismatch. The allowed ranges, `temperature` 0–2 and `topP` 0–1 with both ends included, were chosen when DeepSeek and Gemini were the models; Qwen was added later (ADR 050). Checked against the real APIs on 2026-12-05, Qwen refuses `temperature` 2 ("Temperature should be in [0.0, 2.0)") and DeepSeek refuses `topP` 0 ("the valid range of top_p is (0, 1.0]"). Such a refusal is a client error, not retried (ADR 039), so an agent stored at either value would fail every run.

Four things need deciding: how stored values reach the model, what usage is stored, whether the chat shows it, and what happens at the range edges.

## Options considered

- **Stored values:** send them as stored; make both optional, with none meaning the provider's default and existing default rows set to none; or send them, but move the default temperature from 0.7 to 1.0 and migrate agents still on 0.7.
- **Usage:** three totals (prompt, completion, total tokens), the same for every provider; or the totals plus cached prompt tokens and reasoning tokens where a provider reports them.
- **The chat:** store usage only; show the run's total on its folded line; or show each reply's tokens in the trace.
- **The edges:** narrow the ranges to what every provider accepts and migrate stored edge values; keep the ranges and replace an edge value per provider when sending; or keep the ranges and let such runs fail.

## Decision

Every model call of a run sends the agent's `temperature` and `topP` as they were when the run started, on all three models, including the call without tools that follows a refused `terminate`. They go in the run's request options beside `internalToolExecutionEnabled = false`, which request options would otherwise reset (ADR 040); each provider merges them into its own options and keeps its model name. The model beans keep their default options, DeepSeek's and Gemini's with Spring AI's default temperature; the run's options set both values on every call and replace them, so the agent's are the ones sent. Qwen's thinking stays at its default. Every agent stored today has the defaults 0.7 and 1.0, so existing agents on DeepSeek and Qwen now sample at temperature 0.7, and Gemini's stay at 0.7; no model was sent a `topP` before, so each used its provider's default, and all now get 1.0: an agent's settings fully describe its sampling, which keeps evaluation runs comparable.

`temperature` is at least 0 and below 2, and `topP` above 0 and at most 1: the values all three providers accept. Anything else gets `400` naming the field. A migration (`V7`) sets a stored `temperature` of 2 or more to 1.9 and a stored `topP` of 0 or less to 0.05, without changing the agents' `updated_at`; every other value stays. The form's sliders run 0–1.9 and 0.05–1, and the agent form and profile no longer say the values are unused. What is stored is exactly what is sent.

Each assistant reply saved from a model call stores the call's usage in its metadata, `usage` `{ promptTokens, completionTokens, totalTokens }`, as Spring AI reports it from the provider. A provider that reports none gives no `usage`; Spring AI's Gemini model then reports all zeros, and a usage whose counts are all zero is treated as none, since no real call uses no tokens. Notices and tool results have none, and earlier messages read as having none; the metadata already leaves out absent fields and ignores unknown ones, so no data changes. The usage never goes back to the model. The chat does not show it: the evaluation reports will set cost beside quality.

Owner, 2026-12-05.

## Trade-offs

- Existing agents change behaviour from their next run: on DeepSeek and Qwen the temperature becomes 0.7 where DeepSeek used 1.0 and Qwen its provider's default (Gemini's was already 0.7), and on every model `topP` becomes 1.0 where each provider used its own default (by their documentation 0.95 for Gemini, and 0.8 or 0.95 for Qwen depending on thinking). Runs from before and after this change are not comparable.
- The agent's values win only because every call sets both: a later change that left one out would bring back the model bean's default for it.
- An agent stored at an edge value is changed by the migration, not by its owner. Few agents can be affected, and the alternative is an agent that never answers.
- The ranges are the intersection of three providers' limits. A model added later must be checked against them, and may narrow them again.
- Three totals hide what a provider breaks down: DeepSeek's cache hits, which it charges less for, and Qwen's reasoning tokens. Qwen thinks by default and counts its thinking inside the completion tokens, so the stored totals include it: checked on 2026-12-05, a one-sentence answer cost 13 completion tokens with thinking off and 106 with it on, 90 of them reasoning (Qwen's `text_tokens` field repeats the completion count, which made it look otherwise). A real-API test pins it. Gemini, by its API documentation, reports its thinking separately and counts it in the total only, so for Gemini the prompt and completion tokens add up to less than the total; this is not checked against the real API, since Gemini is no longer tested there. What part of a run's tokens went into thinking is not stored.
- A reply that is not saved, because it was empty, does not record its usage, so a run's stored tokens can be slightly below what it used.
- The API accepts values between the form's steps, such as a temperature of 1.95: the profile shows it rounded to one decimal, but the form sends only the fields the owner changed, so saving other edits keeps the stored 1.95, and that is what runs send. Moving the slider replaces it with a step.
