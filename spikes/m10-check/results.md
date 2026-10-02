# M10 check: prompt tokens with Jev on and off (2026-10-03)

With Jev on, 16 of 20 messages used fewer prompt tokens, and the 20 used
171,541 prompt tokens against 178,876 with Jev off (4.1 % fewer). Jev's
skill pick matched S-5's label for all 20 messages. The harness is
`app/src/test/java/app/jonaki/run/M10TokenCheck.kt`; it runs the app's own
prompt builder, tools, agent loop, OpenRouter provider and Jev decider, and
runs only with `JONAKI_M10_CHECK=1`. Raw numbers per message are in
`results.json`.

Set-up: main model `deepseek/deepseek-v4-flash` ($0.028 in, $0.056 out per
million tokens) with the default routing (private, then cheapest); the
messages en-01 to en-07, bn-01 to bn-07 and mx-01 to mx-06 from
`testdata/jev/s5-labels.json`; S-5's 14 facts as unpinned global facts; the
4 built-in skills; step budget 3, output cap 1,200 tokens; web_search
answered by a fixed list of three results (one off-topic) so searches cost
nothing; no Gemini key, so youtube_summarize is not offered. Each message
ran in a fresh thread, first with Jev off, then on. "Prompt tokens" is the
sum of `usage` input tokens over every request of the message, as the
request log counts them.

| Measure | Jev off | Jev on |
|---|---|---|
| Prompt tokens, 20 messages | 178,876 | 171,541 |
| Median per message | 8,196 | 9,301 |
| Messages with fewer tokens | | 16 of 20 |
| Requests | 52 | 58 |
| Prompt tokens per request | 3,440 | 2,958 |
| The 15 messages with the same number of requests | 138,262 | 117,443 (15 % fewer) |
| Main model cost | $0.0153 | $0.0156 |
| Jev cost (20 messages plus search filtering) | | $0.0019 |

A request is about 480 tokens (14 %) smaller with Jev on, because the
system prompt loses the skill list and the 14 facts while the message gains
a short note. The total gains less than that because the model sometimes
took more steps with Jev on: en-07, bn-01 and mx-04 used 1 or 2 more
requests (en-07 searched the web for the commute although the note gave it
both facts). The median rises for the same reason. The model's step count
varies between runs of the same prompt, so one run per mode cannot separate
Jev's effect on steps from chance.

Limits: the provider's cache served most input in both modes (165,848 and
150,036 cached tokens), so the money saved is smaller than the token count
saved; with 14 facts and 4 skills the system prompt sections are small, and
a larger memory would save more. Cold Jev calls can exceed 1.5 s: a first
smoke run had Jev time out on en-01 and fall back to the full skill list.

Cost of the check: $0.0072 (smoke run on 2 messages) plus $0.0333 (this
run).
