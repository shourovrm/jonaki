# Making Jonaki a better personal agent (research, 2026-11-16)

Status: research only; nothing is built and no decision is taken. Every idea
below needs a `proposed` entry in `DECISIONS.md` and the user's approval
before code. Written from a Claude session on 2026-11-15/16 that read the
repo at v0.9.0 (last commit 2026-10-25): AGENTS.md, PRODUCT.md,
DECISIONS.md, STATUS.md, README.md, and the code of the agent loop,
approvals, memory, scheduler, MCP and phone tools.

What the user asked, in order:
1. Summarise what Jonaki does today and where it is weak as a personal agent.
2. Compare it with Grok Bot (xAI), Meta Muse and Claude Duet (Anthropic):
   persistent agents, cloud computer, connectors, routines, proactive
   behaviour, action review, goal tracking.
3. Brainstorm features that use Jonaki's advantages (runs on the phone,
   private, local models, the user's own keys).
4. For each idea: possible or not, effort, module, risks.
5. Rank the ideas and recommend where to start.
6. Later: add a UI/UX revamp; ask whether the competitors give each user a
   VM and how a solo developer could match it; compare with Hermes Agent;
   how to keep Jonaki working reliably on the phone.

---

## 1. Jonaki today

### Strengths

- **Any model**: nine cloud services, Ollama on the LAN, GGUF models on the
  phone (`providers/local-llama`), Jonaki Free. Cost per answer and service
  balance are shown.
- **Agent loop** (`core/agent/AgentLoop.kt`): streamed answers, a step
  budget per message, read-only tool calls run in parallel, messages sent
  mid-run are queued and picked up at safe points, every step saved as it
  happens, Stop works.
- **Approvals** (`ApprovalPolicy`, `PermissionBroker`): Ask / Auto / Bypass
  modes, "Allow all in this thread", always-allow rules in Settings. Risky
  calls only ever get "Allow once". Once a thread has read outside content,
  anything that sends data out always asks in every mode; a call to a web
  address the thread never saw also asks. The optional Jev guard can skip
  the card for clearly safe actions but never denies.
- **Memory**: facts at thread, project and global scope with dates (newer
  fact wins). Edit, pin, restore, export. Global facts and facts saved after
  reading the web wait for review. A background model picks up missed facts
  (D-036).
- **Other tools**: subagents with budgets, skills (including agent-proposed
  ones), reports and slides, Office files, offline JavaScript and Python,
  image and video generation.

### Weaknesses as a personal agent

1. **It never starts anything.** The only automation is the schedule tool: a
   prompt at a set time (once, daily, weekly). No briefing, no checking for
   changes, no reaction to events.
2. **Background runs are short and fragile.** `ScheduledTaskRun` stops a run
   after 9 minutes because WorkManager kills workers at 10. A run that needs
   approval posts a notification and waits, so a late approval means a
   stopped run. Doze and the phone being off delay everything.
3. **It can't reach personal apps.** The phone tool covers calendar,
   reminders, notifications, clipboard and opening apps only. No email,
   messaging or browser automation. MCP servers must be remote and accept
   one fixed header; there is no OAuth, so Gmail, Notion, GitHub etc. are
   hard to connect.
4. **Memory matches words, not meaning.** The memory tool's guideline says
   recall matches letters, not meaning. No embeddings.
5. **No goals and no record of actions taken.** Threads hold chats, not goals
   with progress. No single list of what the agent changed; nothing can be
   undone.
6. **No voice, no widget or quick-settings tile, English-only interface.**

---

## 2. Competitors

### Grok Bot (xAI, beta since 2026-08-11)

- One persistent cloud VM per account (browser, file system, terminal,
  connectors); several named bots share it; MCP supported.
- Routines from repeated requests, run on a schedule. Event triggers (e.g. a
  Slack mention).
- Teach a task: walk the bot through once, it saves the steps as a skill and
  can rerun it on a schedule.
- Approvals: Allow once / Deny / Always allow per action; Auto Review rules
  by action type; purchases show an amount card; login, 2FA and payment
  steps go back to the user; 1Password fills logins without the bot seeing
  them.
- Connectors: Google Drive, Calendar, Gmail, Granola, Slack, Notion, plus
  any MCP or API. Voice, desktop, mobile, Slack, X.
- Weak points: memory cannot be inspected or deleted item by item; xAI
  models only; no free plan.

### Meta Muse (US, September 2026)

- Turns long-term goals into action plans and advances them on its own.
- Proactive suggestions (e.g. a saved recipe reel becomes a grocery list);
  acts on details mentioned once; "forget" specific things.
- Works in the background after the app is closed; returns when something
  changes or approval is needed; full audit trail of what it did and plans
  to do.
- Per-app access levels (email: read only, or read and send). Browser use,
  forms, negotiation.
- Muse Secure VM (a dedicated cloud computer with its own browser); a
  separate Sentinel agent blocks internet access unless it approves.
  Credentials usable without being seen. Payments through Link by Stripe
  one-time cards.
- Free for most needs, subscriptions for heavier use. iOS, Android, web,
  WhatsApp.

### Claude Duet (Anthropic, research preview, October 2026)

- Checks connected accounts every few hours and messages only when
  something needs attention; a short morning brief daily; the user sets
  what to hear about and how often.
- Runs on a VM with its own browser, so the user's devices can be off.
  Notifications when a task finishes or needs review.
- Over 6,000 connectors and plugins; carries over memory, skills and apps
  from the Claude account.
- Shows the exact action and waits before sending, paying, signing or
  deleting; some actions are off-limits even with approval (trading, moving
  money between accounts). Auto-mode classifier for actions; sensitive-data
  classifier (card numbers and IDs rejected; health and finance data shared
  only on explicit instruction).
- Background checks count toward plan usage limits. Known limits: may
  misjudge urgency; weaker at personal errands; cannot yet show its browser.

### Gaps: competitors vs Jonaki

| Capability | Competitors | Jonaki |
|---|---|---|
| Always-on cloud computer | All three | No; runs only while the phone is awake |
| Briefings, proactive check-ins | Duet, Muse | No |
| Event triggers | Grok Bot | No; clock only |
| Goals turned into plans | Muse | No |
| Email and app connectors | All three | Header-only MCP, no OAuth |
| Teach a task, rerun it | Grok Bot | Partly: proposed skills plus the schedule tool |
| Audit trail, action review | Muse, Duet | Steps per thread; no single log, no undo |
| Logins/payments via password manager or payment service | All three | No |

### Where Jonaki is already ahead

- Any model, including on-device. Grok Bot is xAI-only; Muse and Duet use
  their makers' models.
- Memory that can be inspected, edited and exported (Grok Bot can't).
- No subscription; the user pays model services directly.
- Data stays on the device.
- Works outside the US, including Bangladesh; the competitors are US-only or
  close to it.

### Hermes Agent (Nous Research, open source, MIT)

- A background service on the user's own machine or VPS: one gateway
  process connects to Telegram, Discord, Slack, WhatsApp, Signal and more,
  handles sessions, runs cron jobs, delivers voice messages.
- Tools run locally, in Docker, over SSH, Singularity or Modal. Memory,
  skills and sessions in SQLite. Agent-created skills, reviewed and merged
  by a curator. Can expose itself as an OpenAI-compatible
  `/v1/chat/completions` endpoint with a jobs API.

How Jonaki differs:

- **Who is in charge**: with Hermes the server is the agent and the phone is
  a Telegram chat. With Jonaki the phone is the agent; a PC (idea "Jonaki
  Space" below) would be optional extra hands. Without the PC, Jonaki still
  works fully.
- **A real app**: separate threads (the original reason for Jonaki, see the
  planning chat), step cards, approval cards, report viewer, costs, editable
  memory. Telegram shows none of this.
- **The phone itself**: calendar, reminders, notifications, camera, share
  sheet, files, later notification triggers and location.
- **No setup**: install the APK. Hermes needs a machine, an install and a bot
  token.
- **Fewer services in the middle**: Telegram bot chats are cloud chats, not
  end-to-end encrypted. Jonaki talks directly to the chosen model service or
  a local model.
- **Hermes is ahead on**: always-on, terminal and browser, 15+ chat
  platforms, mature scheduling and skill curation.
- One-line positioning: Hermes is a server you message through a chat app;
  Jonaki is an agent in your pocket that can borrow a computer when you have
  one.
- Option: a user who already runs Hermes could pair it as their space
  through its OpenAI-compatible endpoint. Memory and threads would not line
  up, so this is an extra, not the main design.

---

## 3–4. Ideas: possible, effort, module, risks

### A. Morning brief and quiet check-ins, on the phone

- What: a daily brief from calendar, due reminders, open goals (B), facts
  waiting for review, connected MCP sources. Every few hours a cheap or
  local model decides whether anything is worth a notification.
- Possible: yes, with existing parts (WorkManager, notifications, the D-036
  background model). Effort: medium.
- Where: `core/proactive` (triage rules, threshold), `app/.../proactive/`
  (worker), a Settings page.
- Risks: cost is the user's (cap per check; local model for triage); Doze
  can delay check-ins by hours; too many notifications (start with the brief
  only).

### B. Goals with plans and check-ins

- What: a goal record with target, plan, milestones, check-in rhythm,
  progress log, linked thread or project. The agent proposes the plan; the
  user approves. Check-ins reuse the scheduler. Muse's headline; Duet lacks
  it.
- Possible: yes. Effort: medium.
- Where: `core/goals` (model, Room tables), `tools/goals` (create, update,
  log; side effect `CHANGES_APP_DATA`), `feature/goals`.
- Risks: low on privacy; nagging (easy snooze).

### C. Activity log, undo, per-routine limits, approval inbox

- What: one Activity screen listing every change the agent made across
  threads (what, which tool, which approval allowed it) with Undo where
  possible (delete the reminder or event, restore the file version). Each
  scheduled routine gets an approved scope, e.g. "may create reminders and
  notify; anything else waits in the inbox". The inbox replaces the
  9-minute stall: the run finishes and the action waits.
- Possible: yes; `ApprovalPolicy` is a pure function, so a routine-scope
  input fits. Effort: medium.
- Where: `core/agent` (policy, action journal), `core/storage`,
  `feature/activity`.
- Risks: undo is best-effort for anything that already left the phone; the
  UI must say so.

### D. OAuth for MCP and ready-made connector entries

- What: OAuth with PKCE through Custom Tabs; tokens in the Keystore-backed
  `SecretStore`; preset entries for well-known remote MCP servers (Notion,
  GitHub, Google where a remote server exists); read-only or read-and-write
  per server.
- Possible: yes. Effort: medium.
- Where: `tools/mcp`, plus a small new `core/mcp-auth`.
- Risks: token storage; every result is outside content (existing rules
  cover it); some services have no remote MCP server.

### E. Phone event triggers

- What: "when X happens, run Y" on events only the phone sees: a
  notification from a chosen app (bank, courier, ride-hailing), arriving at
  or leaving a place, charging on Wi-Fi, a calendar event starting, text
  shared to Jonaki. The strongest angle the cloud agents can't copy.
- Possible: yes; notification events need `NotificationListenerService`.
  Effort: medium to hard.
- Where: `core/triggers` (rules, matching), `tools/triggers`; Android
  listeners in `app/`.
- Risks: notification text must be outside content (prompt injection); each
  permission needs a decision; Android 13+ "restricted settings" blocks
  sideloaded apps from enabling the notification listener until the user
  allows it in App info (needs a setup guide); battery.

### F. Local-only privacy mode

- What: mark a thread, project or fact "this phone only"; those turns use
  the GGUF or LAN model. A local pass removes card and ID numbers before
  anything goes to a cloud model. A badge shows which model saw what.
- Possible: yes, with `providers/local-llama`. Effort: medium.
- Where: `core/agent` (provider choice), a small `guards/pii`.
- Risks: small local models are weak at tools (give local-only threads the
  short tool list); redaction will sometimes miss, so never call it a
  guarantee.

### G. Teach a task / save as a routine

- What: after a good run, "Save as routine" turns the thread into a skill via
  `propose-skill`, then attaches a schedule or trigger. Matches Grok Bot.
- Possible: yes. Effort: easy to medium.
- Where: `tools/propose-skill`, `feature/chat`.
- Risks: low; show the saved steps for review.

### H. Memory that matches meaning

- What: a small on-device embedding model (GGUF through the existing
  llama.cpp runner) beside keyword search, also for `search_chats`.
- Possible: yes. Effort: medium.
- Where: `core/storage`, `tools/memory`.
- Risks: a download of tens of MB; battery while indexing.

### I. Jonaki Space: the user's own computer (see section 6)

- Possible: yes; D-004 already planned "SSH to PC or VPS later". Effort:
  easy–medium (tools only) to hard (agent loop on the PC).
- Where: new `server/companion` (or a separate repo/image), a preset in
  `tools/mcp`.

### J. Voice, home-screen widget, quick-settings tile

- What: push-to-talk with Android's speech recognizer; a widget showing the
  brief; a tile for a quick ask.
- Possible: yes. Effort: easy to medium.
- Where: `feature/chat`, `app/`.
- Risks: recognition quality depends on the phone.

### K. Operating other apps through Accessibility

- Possible technically; effort hard. Where: `tools/app-control`.
- Risks: very high (full control of the phone); restricted settings apply;
  Google Play bans this use (irrelevant while shipping on GitHub, but it
  closes the Play door). Defer.

### L. Spending limits per routine and a model ladder

- What: a monthly cap per routine; escalate local → cheap → frontier only
  when needed. Cost data already exists.
- Possible: yes. Effort: easy.
- Where: `core/agent`, `core/model-catalog`.
- Risks: low.

### M. UI/UX revamp for general use

Observed in `docs/screenshots/chat.png` and `approval.png` and the string
files:

- One answer is split into many pieces: a steps card, then "I'll search for
  that." with its own copy button, a "Thinking" toggle, then the answer.
  Several "Let me check…" notes each get a copy button and a Thinking toggle,
  so the agent's commentary looks like real messages.
- Five pills always sit above the message box (model, context %, cost, web,
  safety); the model name is cut to "Spac…".
- Approval cards use code names ("Allow edit_file?" and a raw path).
- Home is only a thread list; briefs, goals, the inbox and routines would
  have nowhere to appear.
- `feature/settings` is the largest screen module (~8,000 lines, 128
  strings); D-187 grouped it, but everything is visible at once.
- The empty chat says "Hi!" and hints at nothing Jonaki can do.
- Thread actions are split between the ⋮ menu (Rename, Memory, Skills,
  Approvals) and separate sheets (style, model).

**M1. Cleaner chat** (easy–medium; `feature/chat`, `core/ui`)
- One collapsible work block per answer: steps, "Let me check…" notes and
  thinking together, with one live line ("Searching the web · step 3"). The
  final answer stands alone with one action row. Still "show the work":
  folded, not hidden.
- Above the message box: the model chip (full name, two lines if needed)
  plus one ⋯ chip. Context, cost, web and safety move to a thread sheet;
  cost appears inline only above a user-set limit.
- Plain-language approval cards ("Edit the report 'Bangladesh largest
  cities'?") with a Preview of the change; a human action label per tool
  (`Tool` already has `actionOf`).
- Web answers end with tappable source chips from the steps.
- Empty chat shows 3–4 starter chips based on what is set up.
- One Thread info sheet replaces the ⋮ items and separate sheets.

**M2. "Today" home screen** (medium; `feature/threads` or new
`feature/home`)
- Top to bottom: the brief (A), things waiting (approval inbox from C, facts
  and skills to review), active goals (B), running and scheduled tasks,
  recent threads.
- Notification action buttons to approve or deny without opening the app.
- Widget and quick-settings tile (J).

**M3. Simpler settings** (medium; `feature/settings`)
- Basic (model and key, web search, notifications, memory review) and
  Advanced (the rest).
- A "What Jonaki can do" checklist: each capability shows Ready or Set up,
  one tap fixes it. Service cards move under Advanced.

Risks: the chat module is ~7,800 lines, so regressions are likely (ship
behind a switch, keep previews and tests); power users must still reach
costs, context and timings in one tap; every new screen must pass the D-029
check (40-character name at 360 dp, font scale 1.3); follow the repo
process: an HTML mockup in `docs/mockups/` and a `proposed` decision first.

---

## 5. Ranking

| Rank | Idea | Effort |
|---|---|---|
| 1 | M1. Cleaner chat | Easy–medium |
| 2 | C. Activity log, routine limits, approval inbox | Medium |
| 3 | Agent browser on the phone (section 6) | Medium |
| 4 | A + M2. Morning brief on a Today home screen | Medium |
| 5 | I. Jonaki Space, tools only | Easy–medium |
| 6 | B. Goals, shown on Today | Medium |
| 7 | D. OAuth for MCP and connector entries | Medium |
| 8 | M3. Simpler settings | Medium |
| 9 | E. Phone event triggers | Medium–hard |
| 10+ | G, F, L, H, J, Jonaki Space with the agent loop, K | — |

Recommendation: M1 first (cheapest change every user notices), then C
(foundation for safe background work; also fixes stalled runs), then the
agent browser, then the brief (A) together with the Today screen (M2). Goals
(B) follow on the same screen. D unlocks personal apps; E is the feature
cloud agents can't copy.

---

## 6. A "computer" for each user without hosting VMs

All three competitors give each user a cloud VM (Grok Bot: VM with browser,
files, terminal; Muse: Muse Secure VM with browser; Duet: VM with browser).
A solo developer should not host machines: server bills, abuse, security
work, responsibility for users' logins. Two spaces Jonaki can use instead:

### Option 1: the phone as the space

Jonaki already has thread folders, offline JS and Python, and the hidden
WebView that `web_fetch` renders pages in (D-131). Missing piece: an agent
browser.

- A visible WebView where the agent opens sites, clicks, fills forms and
  reads pages, while the user watches and can take over. Duet cannot show
  its browser yet.
- The user signs in to sites themselves. androidx.webkit multi-profile
  (`ProfileStore`, `Profile`, each with its own cookies and storage) keeps
  each space's logins separate; requires a runtime check of
  `WebViewFeature.MULTI_PROFILE`.
- Where: `tools/browser`, WebView implementation in `app/` (same split as
  `web_fetch`).
- Limits: runs only while the phone is awake and the foreground service is
  up; prompt-injection rules matter more because the agent acts on pages it
  reads.

Avoid on the phone:
- A Linux environment inside the app: D-004 rejected proot (size, hangs) and
  Termux (second app).
- Android's own Linux Terminal (Debian VM via AVF, Android 16): limited to
  some devices (reports say Samsung is excluded and stock Snapdragon phones
  may not be supported), and it is a separate app for people; no supported
  way for another app to drive it was found.

### Option 2: Jonaki Space on the user's own computer

"Bring your own computer", like bring your own keys. A PC, old laptop,
Raspberry Pi or a VPS the user rents.

1. One install: a Docker container or one-line script with a shell, a file
   folder and headless Chromium with a live view, all exposed as MCP tools.
2. Reuse existing MCP servers (e.g. a Playwright browser server, a
   filesystem server) instead of writing new ones; most work is packaging
   and setup.
3. Safe connection: Tailscale or an outbound tunnel; nothing open to the
   internet.
4. QR pairing: the computer shows address and pairing token; Jonaki saves
   "My computer" as an MCP server (Streamable HTTP and header tokens, D-104,
   already supported).
5. Jonaki's rules still apply: sending data out or deleting still asks;
   space output is outside content.

Key finding: `core/agent`, `core/tool-api`, `core/provider-api`,
`core/model`, `providers/openai-compatible`, `tools/web-search` and
`tools/memory` use the `jonaki.jvm.library` plugin (plain JVM). Only
`core/storage` is Android (Room). So a later version of the space could run
Jonaki's own loop on the PC around the clock, with the phone as the remote
for results and approvals. That removes the 9-minute limit and Doze delays.

Risks: a shell is powerful (keep it inside the container, keep always-ask);
the computer must be on (phone falls back); Docker/Tailscale is hard for
non-technical users (guide, QR, optional); support load.

Path: (1) agent browser on the phone; (2) Jonaki Space, tools only; (3)
Jonaki Space running the agent loop.

---

## 7. Keeping Jonaki working on the phone

Jonaki can't be always on, and doesn't need to be: even Duet checks only
every few hours. Most personal-agent work is a few well-timed runs plus quick
reactions to events. The goal is "not always on, always ready".

Why runs stop today:
- Doze and app standby; some manufacturers kill apps more aggressively.
- WorkManager stops a worker at 10 minutes (runs are cut at 9).
- A run waiting for approval stalls until stopped.
- Android 15 limits the `dataSync` foreground-service type, which Jonaki
  uses, to about 6 hours a day. **Not verified in this session; confirm
  before relying on it.**

Design fixes:
1. **Resumable runs**: save loop state after each step so a killed run
   continues. A long task becomes a chain of short jobs; each does what fits
   in 9 minutes, then queues the next. (`core/agent`, `app/.../schedule`)
2. **Never wait inside a run**: approvals go to the inbox (C); the run ends
   cleanly; approving starts a short follow-up run.
3. **Batch heavy work**: WorkManager constraints like charging + Wi-Fi for a
   night shift (long research, memory clean-up, indexing); the brief is
   ready at wake-up.
4. **Exact alarms only when the time is noticed** (brief, reminders);
   everything else inexact.
5. **Events instead of polling**: phone events (E); optionally a paired
   space or webhook wakes the phone, e.g. UnifiedPush through ntfy (no
   Google push service).
6. **Cheap first checks**: a local or very cheap model decides whether a full
   run is needed.
7. **Catch up on missed runs**: after restart or app open, a missed task runs
   once and says it ran late; missed runs never pile up.
8. **Reliability page**: per task, last run, delay, whether and why it was
   stopped; a one-tap guide to setting battery use to Unrestricted for the
   phone's maker (D-188's "say what happened").
9. **Hand off to the space** when it is online for around-the-clock tasks;
   the phone takes over when the PC is off.

Efficiency argument: cloud agents keep machines running all day and charge
subscriptions; Jonaki spends battery and money only when there is work.

Before building: measure for a week on the author's phone (planned vs actual
start time of each scheduled run, how often runs were stopped), per the
"claim nothing you have not run" rule. Fixes 1 and 2 are the likely first
priorities.

---

## Sources

- Grok Bot overview (xAI docs): https://docs.x.ai/grok-bot/overview.md
- What is Grok Bot? (We The Flywheel): https://wetheflywheel.com/en/ai-assistants/grok-bot/
- Introducing Muse (Meta): https://about.fb.com/newsroom/introducing-muse-personal-ai-agent/
- Everything new coming to Muse (TechCrunch): https://techcrunch.com/2026/09/23/everything-new-coming-to-metas-ai-agent-muse/
- Introducing Claude Duet (Anthropic): https://claude.com/blog/claude-duet
- Hermes Agent docs (Nous Research): https://hermes-agent.nousresearch.com/docs
- Hermes Agent (Nous Research): https://nousresearch.com/?p=5667
- Hermes Agent docs mirror: https://hermesatlas.com/projects/mudrii/hermes-agent-docs
- androidx.webkit ProfileStore: https://developer.android.com/reference/androidx/webkit/ProfileStore
- androidx.webkit Profile: https://developer.android.com/reference/kotlin/androidx/webkit/Profile
- Android Linux Terminal / AVF guide: https://cdn.jsdelivr.net/gh/ferrumclaudepilgrim/claude-code-android@main/docs/avf-guide.md
- Linux Terminal on more devices (Android Authority): https://www.androidauthority.com/galaxy-z-flip-7-linux-terminal-3578675
- Jonaki repo: https://github.com/shourovrm/jonaki
