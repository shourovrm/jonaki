# Spike S-5 results (2026-10-03)

Jev (`typesafe/jev-1.13`, answered by `typesafe/jev-1.13-20260917`) picked
the right skill for all 40 labelled messages and judged the durable-fact
question right for all 40, in Bangla and mixed Bangla-English as well as in
English. Each message was one call to OpenRouter's decisions endpoint with
16 questions: one skill choice over the 4 built-in skills plus "none", one
durable-fact noul and one relevance noul for each of 14 saved facts. The
labels are in `testdata/jev/s5-labels.json` (14 English, 13 Bangla, 13 mixed
messages; 8 hold a durable fact; 22 need at least one fact). Raw answers of
both runs are in `results/`; `run_s5.py score <file>` prints the tables.

A "confident" answer is one the app acts on: a choice with confidence of at
least 0.6, or a noul (a yes/no probability) of at least 0.6 or at most 0.4.

## Accuracy, run 1 (run 2 in brackets)

| Question | English | Bangla | Mixed | All |
|---|---|---|---|---|
| Skill, top choice right | 14/14 (14/14) | 13/13 (12/12) | 13/13 (13/13) | 100 % (100 %) |
| Skill answers that were confident | 14/14 | 13/13 | 13/13 | 100 % |
| Durable fact, confident and right | 14/14 (14/14) | 13/13 (12/12) | 13/13 (13/13) | 100 % (100 %) |
| Memory, kept set equals the label | 10/14 (9/14) | 11/13 (10/12) | 10/13 (10/13) | 78 % (74 %) |
| Memory, labelled facts kept | 12/12 (11/12) | 10/10 (10/10) | 9/10 (9/10) | 97 % (94 %) |
| Memory, other facts dropped | 180/184 | 170/172 | 170/172 | 98 % (98 %) |

"Kept" means every fact Jev did not confidently reject, so an unsure fact
stays in. Dropping unsure facts as well moved the exact-set score from 78 %
to 80 % in run 1, a difference of one message. Run 2 lost one call (bn-07)
to a connection reset, so it scores 39 messages.

The memory errors are of two kinds:
- Seven of the nine extra picks are fact 1, "The user lives in Mirpur,
  Dhaka", added to recipe, hotel, phone and itinerary questions. A city is
  defensible context for those; the labels said no. The cost is one line.
- Both missed facts are the same case: the Bangla fact "ব্যবহারকারীর মেয়ে
  তিথি ক্লাস ফাইভে পড়ে" was not linked to the English or Latin-script
  messages "My daughter starts maths tuition…" (run 2) and "Tithi র school
  এর annual sports day…" (both runs). A fact in one script and a message in
  another can be missed.

## Latency and cost

| Measure | Run 1 | Run 2 |
|---|---|---|
| Median latency | 0.43 s | 0.42 s |
| p90 latency | 0.79 s | 0.61 s |
| Slowest call | 1.26 s | 1.53 s |
| Calls over the 1.5 s limit | 0 of 40 | 1 of 39 |
| Input tokens per call | 2,280 | 2,280 |
| Cost per call (OpenRouter `usage.cost`) | $0.000096 | $0.000096 |
| Cost of the run | $0.003830 | $0.003734 |

Latency was measured from this PC, with a 10 s client timeout so that slow
answers could be counted. A first single-question probe took 1.43 s, which
suggests the first call after a pause is slower. The phone adds its own
network time. Spike total: $0.007577 (two runs plus a $0.000013 probe).

## Recommendation

Use Jev for all messages, acting only on answers that reach the 0.6
threshold. Splitting by language would gain nothing: Bangla and mixed
messages scored the same as English on skills and the durable-fact gate,
and English scored lowest on the memory set. Keep facts Jev is unsure about,
since a missed fact costs more than an extra line. The cross-script miss is
a known limit; the memory tool's recall stays available to the model.
