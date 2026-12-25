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

## Amendment, 2026-12-25

The owner asked for the intro and the Carry on card to be the same height, without the gap under the intro's
button. This replaces look 4A (the card ending after its chats); the rest of decision 5 stands.

- The top row stretches both cards to one height, which the intro sets.
- The intro gains a box for each RAG mode, with its name and the description the backend gives, and its button
  moves to the bottom of the card.
- Carry on shows three chats at once, sharing the card's height, and the rest scroll inside the card. With one or
  two chats each row keeps a third of the card, so rows always look alike; with none, the card's note sits in its
  middle (owner).
- While the modes load, three empty boxes hold their place; a load that fails leaves them out. A cut title or agent
  name shows in full on hover.

## Options considered

- **When a chat reply holds markup:** ask again once, then fail (chosen); fail at once, which loses a chat a second
  call would have saved; or read the markup as real tool calls and run them, which depends on an undocumented
  format that may change.
- **How markup is recognised:** a list of markers in configuration (chosen); markers per model in the model registry,
  more precise but more configuration; or markers in the runtime's code, which would name a provider there.
- **Where the fix applies:** chat runs only (chosen), or chat and evaluation runs, which would make new evaluation
  figures differ from the published ones on the cases with markup.

## Decision

1. **Markup in a chat reply is a failed step, asked again once.** A chat run's reply with no tool calls whose text
   holds any configured marker is not saved. The model is called once more for the same step; if that reply holds
   a marker too, the run ends with the "model did not respond" notice and Try again, like any failed call (ADR 102).
   The second call counts against an Agentic run's model calls like any other (ADR 095): it is not made once the
   calls are used up, which ends the run with the same notice, and when it is the last call it is made without
   tools and runs none.
2. **The markers are configuration.** `thinkxecai.chat.tool-call-markers` lists them; it holds DeepSeek's marker
   today, in both widths of its bars: two full-width bars on each side of `DSML`, as the stored answer showed, and
   one. The runtime names no provider, and another model's markup is one more entry (the owner's rule on generic
   error handling).
3. **A streamed reply's text stops at a marker.** While a chat reply streams, the text so far is published only up
   to the first marker, and an end that could be the start of one is held back until more text arrives, so the
   user never sees markup appear.
4. **Evaluation runs are unchanged.** They keep saving what the model wrote, so new runs stay comparable with the
   published figures (owner, 2026-12-25).
5. **The look fixes, chosen by the owner:** the latest evaluation shows its date under the status (3A); the Carry
   on card ends after its chats (4A); a run's Scorings come before its case list (5A). The rest keep today's look:
   the legend leaves out empty modes, header facts wrap between words, "its" for one case, the timer counts from
   the run's start, and the chat's agent picker groups agents by mode as the run form does.

## Trade-offs

- A chat may take one more model call when the markup appears; a reply that keeps writing markup ends the run.
- An Agentic chat whose last allowed call writes markup ends with the notice rather than going past its limit.
- Only listed markers are recognised; another model's markup needs one more entry in the setting.
- The three test answers with markup stay in the published figures as measured.
- ADR 104's retirement of the markup fix is reversed for chat only.
