# Session log, 2026-11-16 to 2026-11-17

This log records one working session on Jonaki, after the release v0.9.0. The
session ended early because of a power cut at home; nothing was in progress
at that moment. The next session starts from the section "Next steps" below.
Each decision named here has its full entry in `DECISIONS.md`.

## State at the end of the session

- `main` is at the commit that adds this file. It holds 25 commits made in
  this session after v0.9.0, all pushed to GitHub on 2026-11-17. No tag and
  no release were made; the released version is still v0.9.0.
- The last full run of `gradle testReleaseUnitTest assembleRelease lintRelease
  --offline` ended in `BUILD SUCCESSFUL` on commit `4fb127b`. Only documents
  changed after it.
- The test phone (A059) runs the build of `4fb127b` (still version 0.9.0,
  code 23), installed with `adb install -r`. Its database is at Room v14, so
  the released v0.9.0 (Room v13) cannot be installed over it without clearing
  the app's data.
- Decisions: D-194 is `accepted`. D-195 to D-200 are `proposed`; D-195 to
  D-199 are built, D-200 is not. Only the user changes a status.
- No paid test request was sent in this session.
- Gradle on the laptop is 9.9.0 since a system upgrade on 2026-11-16. It
  needed one online run to fetch its Kotlin library; offline builds work
  again. `AGENTS.md` still names 9.7.1.

## What the session did

It started from `docs/personal-agent-competitors-2026-11-16.md`, a research
document with ideas A to M for making Jonaki a better personal agent.

| Decision | What | State |
|---|---|---|
| D-194 | Cleaner chat: notes and reasoning inside the run block (long notes fold to three lines), a chip per site an answer read, approval cards that ask in plain words and preview file changes | Built, on the phone. Mockup `docs/mockups/cleaner-chat.html` |
| D-195 | Settings > Models > "Background model" for saving memory, naming threads and summarising; a failed background job is retried on the thread's model | Built, on the phone. The user confirmed the memory-save error is gone |
| D-196 | A thread's video model is chosen in the model sheet and kept | Built, on the phone |
| D-197 | MCP: "Add server" is a page with six known servers, "Paste a config" and "Enter by hand" | Built, on the phone. Mockup `docs/mockups/mcp-add-server.html` |
| D-198 | Each scheduled run is logged (planned, started, ended, how it ended); "Past runs" under Settings > Reminders and schedule. The 9-minute limit no longer stops the user's own chat | Built, on the phone |
| D-199 | A scheduled task's approval notification asks the plain question and carries "Allow once" and "Deny"; each step records where its approval was answered (new column `steps.approvalSource`, Room v14) | Built, on the phone |
| D-200 | An Activity page: approvals that wait, then every change Jonaki made | Proposed only. Mockup `docs/mockups/activity-and-approvals.html`, phones 3 to 5 |

Also: the MCP server form now labels its fields "Header for the key
(optional)" and "API key or token" (`ea79b6c`), because the user could not
see where an API key goes.

D-199 is narrower than its first text, and its Outcome says so: only
scheduled tasks post the approval notification, and a call that ran without
a card leaves `approvalSource` empty.

## Not verified on the phone

Each of these needs either a paid test message (ask the user first) or a
scheduled task that fires:

- D-194: an approval card with its new title and Preview; a turn while it
  runs; the check at 360 dp and font scale 1.3.
- D-196: a video made with a picked model.
- D-197: a pasted JSON config; saving a server from either page; the new
  field labels.
- D-198: a logged run and the "Past runs" list. The phone has no scheduled
  task, only two reminders from October.
- D-199: the notification, its two buttons and the unlock before Allow. The
  receiver has no unit test because it needs Android.

## Branches and worktrees

- `main`: all work of this session. Pushed.
- `worktree-agent-a3724d9efa58b5358`: five commits from 2026-10-03 that are
  not on `main` (the M10 Jev decider work: `296b9c9` to `91b8b24`). This
  session did not touch it. Pushed so that it is not lost; whether it is
  still wanted is the user's call.
- `m7-m8`, `worker-k` to `worker-p` and the nine other `worktree-agent-*`
  branches: every commit is already on `main`. Not pushed.
- All 17 worktrees under `.claude/worktrees/` were clean. The main checkout
  was clean before this file was written.

## Next steps

1. The user creates one or two daily scheduled tasks, for example "every
   morning at 7, save a short plan for the day to today.md". That shows the
   D-199 notification and starts the week of measurement for D-198.
2. Build D-200, the Activity page, from phones 3 to 5 of
   `docs/mockups/activity-and-approvals.html`. The user said "go ahead" to
   the mockup on 2026-11-17. It reads the steps table (with
   `approvalSource`) and `files/scheduled-runs.json`, and stores nothing
   new. A changing step with an empty `approvalSource` is shown as "Allowed
   without asking".
3. After a week, read "Past runs" and decide the background reliability work
   (section 7 of the research document).
4. With the user's yes for 2 or 3 cheap paid messages, do the checks under
   "Not verified on the phone".
5. Later, each with its own decision: undo on the Activity page (Jonaki
   keeps no earlier version of a file today); an approval notification for
   ordinary chats; OAuth and several headers for MCP; a better memory system
   (memory that matches meaning), which the user asked for.

## Working rules the user set in this session

- Reading goes to haiku subagents. Coding is split into small tasks, one
  haiku each; the main session plans, briefs, reviews the diff, runs the
  checks and commits.
- The phone is the user's: before any `adb` input, check that Jonaki is the
  app in front.
