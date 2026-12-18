# Status — 2026-12-18
Phase:        D-186 to D-199 built. D-201 (ChatGPT sign-in) built 2026-12-18; the user then
              asked for Claude OAuth like pi, built as D-202 (providers/anthropic). D-202 sets
              aside D-201's Claude-as-API-key half. Both sign-in services are added from
              Settings > Models > Add service; only ChatGPT is signed in on the phone.
Active plan:  docs/plans/2026-10-02-v1-plan.md; its resume line points at this file.
Decisions:    D-177 to D-191 and D-194 to D-202 proposed; D-192 and D-194 accepted. Only the
              user changes a status.
Build:        `gradle testReleaseUnitTest assembleRelease --offline` passes (2026-12-18; run
              with the cached Gradle 9.8.2 distribution because no system gradle was on PATH).
              Version 0.9.0, code 23, tag v0.9.0 released; Room v14.
Phone (A059): 2026-12-18 build installed over USB. Seen: Claude plan in Add service with its
              hint, its card, Continue with Claude opening claude.ai (logcat URL matches pi:
              client id, PKCE S256, scopes, code-callback redirect), the paste field and
              Cancel back to idle. Not seen: a completed Claude sign-in, a reply, 360 dp 1.3.
Claude:       Extended thinking is off until thinking signatures can be replayed (D-202).
Next action:  Finish a real Claude sign-in on the phone and check a reply through the plan.
Open:         On device still unseen: D-199 notification, D-194 preview, D-196 video model,
              D-197 pasted config, the error card, the No-model composer, D-198 past runs.
