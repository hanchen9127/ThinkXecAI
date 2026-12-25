# ADR 106: A chat reply that writes tool calls as text is asked again, and the verification's look fixes

- **Status:** Accepted, 2026-12-25

## Context

Verifying the release on a running stack, one Agentic chat answer was the model's tool-call markup written as
text, not a real tool call: the reply carried no tool calls, so the run took the text as its final answer, saved
it and showed it to the user. The same happened to 3 of 193 Agentic answers in the test-split evaluation (ADR 101).
ADR 104 had retired a fix for it as rare. In a chat, a person reads that answer, so it is not rare enough.

The same check found eight smaller problems in the screens: the overview's agent legend listed modes with no
agents, its latest evaluation wrapped its status and date, its Carry on card stretched to the intro's height, the
run page's Scorings sat below every case row, its header facts broke inside words, one sentence said "their" for
one case, the chat's timer started again after a reload, and the chat's agent picker did not group agents by mode.

## Decision

1. **Markup in a chat reply is a failed step, asked again once.** A chat run's reply with no tool calls whose text
   holds any configured marker is not saved. The model is called once more for the same step; if that reply holds
   a marker too, the run ends with the "model did not respond" notice and Try again, like any failed call (ADR 102).
2. **The markers are configuration.** `thinkxecai.chat.tool-call-markers` lists them; it holds DeepSeek's marker
   today. The runtime names no provider, and another model's markup is one more entry (the owner's rule on
   generic error handling).
3. **A streamed reply's text stops at a marker.** While a chat reply streams, the text so far is published only up
   to the first marker, so the user never sees markup appear.
4. **Evaluation runs are unchanged.** They keep saving what the model wrote, so new runs stay comparable with the
   published figures (owner, 2026-12-25).
5. **The look fixes, chosen by the owner:** the latest evaluation shows its date under the status (3A); the Carry
   on card ends after its chats (4A); a run's Scorings come before its case list (5A). The rest keep today's look:
   the legend leaves out empty modes, header facts wrap between words, "its" for one case, the timer counts from
   the run's start, and the chat's agent picker groups agents by mode as the run form does.

## Consequences

- A chat may take one more model call when the markup appears; a reply that keeps writing markup ends the run.
- The three test answers with markup stay in the published figures as measured.
- ADR 104's retirement of the markup fix is reversed for chat only.
