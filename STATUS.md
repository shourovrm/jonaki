# Status — 2026-12-26
Phase:        D-186 to D-199 and D-203 built. D-201 (ChatGPT sign-in) built 2026-12-18; the user then
              asked for Claude OAuth like pi, built as D-202 (providers/anthropic). D-202 sets
              aside D-201's Claude-as-API-key half. Both sign-in services are added from
              Settings > Models > Add service; both are signed in on the phone.
Active plan:  docs/plans/2026-10-02-v1-plan.md; its resume line points at this file.
Decisions:    D-177 to D-191 and D-194 to D-221 proposed; D-192 and D-194 accepted. Only the
              user changes a status.
Build:        `gradle testReleaseUnitTest assembleRelease --offline` passes (2026-12-21, cached
              Gradle 9.8.2). Version 0.9.4, code 27; Room v14.
Output limit: D-203: plan models send their own output limit (128k, 64k for Claude 4.5);
              a length stop is an error card. Seen on the A059 with Claude Sonnet 5.5.
Phone (A059): 0.9.3 installed 2026-12-22. Claude is signed in and answers on the plan (Opus 5.5,
              Sonnet 5.5). Not seen: the length error card itself, 360 dp at font scale 1.3.
Claude:       Extended thinking is off until thinking signatures can be replayed (D-202).
Lessons:      D-204 to D-207 (pictures in answers, save_web_image, quiz cards, search_images on
              Wikimedia Commons) seen on the A059 on 2026-12-21; the teach skill there is current.
Next action:  D-221: Claude lists live models on the A059; find out why ChatGPT shows only its 9 built-in rows. Check the Codex sign-in and Connectors on the phone (GitHub needs a token).
Open:         On device still unseen: D-199 notification, D-194 preview, D-196 video model,
              D-197 pasted config, the error card, the No-model composer, D-198 past runs.
