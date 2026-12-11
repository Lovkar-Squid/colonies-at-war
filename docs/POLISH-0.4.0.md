# Polish pass 0.4.0: what was not fixed, and why

The review passes before the in-game test raised 157 points. Those that were real, small and safe are fixed in the branch; the rest are listed here, one line each, grouped by the chunk they came from. A number is the point's line in the review notes. Points about what was fixed, or already fine, say so in one line.


## C1 - alliances

- 1. Colony ids are keyed alone in the pair map, as in 0.3.0, so on a server with several dimensions two colonies with the same number could be mixed up: a design limit inherited from 0.3.0 (changing the key changes the save format); nothing in the probes covers it.
- 2. The betrayal probe cannot tell the witness rules apart (only the victim's-ally path is exercised): a test gap, listed for a later probe; the rules themselves read right in the code.
- 3. The friend's `/caravan ally offer` is refused before the rank check is reached: acceptable defence in depth; the rank re-check of the packet verbs is not exercised by the rig.
- 4. A login can show 10 lines (header, 8 letters, 'N more'), and letters are not marked read at login: a deliberate reading of the brief, kept.
- 5. The rank re-check on the War Table buttons is a documented 0.3.0 behaviour change (the changelog says so): kept.
- 6. `/war ally`, `/war break` and the offer line in `/war campaigns` say 'colony N' and minutes: op-only commands, cosmetic; left.
- 7. `Standing.breakAlliance` has no caller in this repo but is part of the 0.3.0 API that other mods may call (the Thieves repo links against the bridge); kept, not removed.
- 8. The War Table's button reads 'Leave', which is within the brief's intent: nothing to do.
- 9. A sack by an attacker colony that no longer exists skips the 10-standing offence: a harmless edge case, the pair is at war anyway.
- 10. Whether login marks letters read: the spec is silent; letters stay unread until `/caravan letters` or Mark read.
- 11. A running notice does not stop War Room convoys between allies; the spec's 'no new caravans, trades, asks or help' belongs to the post and the market, which do stop.
- 12. The plan's check 6 says 'conquest' where the command takes plunder, raze or conquer: a wording slip in the plan, the probe uses plunder.
- 13. An alliance offer that meets one from the other side simply replaces the single offer slot, as in 0.3.0: a design choice, not changed.
- 14. Only a refusal starts the re-offer cooldown, not a withdrawn or expired offer: matches the spec.
- 15. Colony ids across dimensions for the pair keys: see point 1.
- 16. The new `/war repair`, `/war raise ... at` and `/war forget at` answers are English literals like the `/war` commands beside them (op-only); the GUI path uses lang keys. Left.
- 17. Allygate check 10 relies on the command result, not on the order count, and was unconfirmed when written: it is part of the green allygate run on this jar.
- 18. The command twins for the wall panel buttons were chosen by the builder (op-only, existing actions): kept as built.

## C3 - post, carter, caravans

- 19. Fixed: rate limiter forgotten when the server stops, and when the tick count runs backwards.
- 20. `/caravan trips` returns the number of trips, so 0 also means a failure and the twins check 14 cannot tell them apart: changing what a command returns would change the twins contract; the load/ask twins in the same check do tell failures apart.
- 21. Postgate check 5 (sweep leaves the guards on the road) is redundant with the earlier check that does exercise the skip: harmless, left.
- 22. A list of paths the rig does not exercise (SEND/CLEAR through the packet, the carter's status lines, arrival letters, the slow-pass cadence, a gift to a non-ally): in-game test items, not defects.
- 23. The bay marks itself dirty every 4th colony tick, which re-sends the building view to watchers: a performance design that would need change-tracking, not a small safe fix; no player-visible fault seen.
- 24. Goods on the porch of a colony that was deleted stay there for ever: the docs promise goods are never dropped on the ground, so they are kept.
- 25. Fixed: 'minutes' now 'min'.
- 26. The llama join check and the sweep cost nothing measurable: no defect.
- 27. How long the rate limiter's per-player state lives: it now ends with the server run (point 19 is fixed).
- 28. What `/caravan trips` returns when nothing is listed: see point 20.
- 29. What becomes of porch goods when the receiving colony is deleted: see point 24.
- 30. Whether the escort walks out with the carter: it does now (CaravanEscort); the spec text was silent.
- 31. How often the bay's view is refreshed to a watcher: see point 23.
- 32. The load-cap contradiction in the plan: the builder followed the probe (a line past the cap is refused whole); the plan allows either.
- 33. A carter that the base AI moves to START_WORKING or WANDER after he marked the trip ready may walk back to the loading tag for up to a second and flash 'loading': short and harmless, and the walk-back is already stopped in idle(); not changed.
- 34. `/caravan send <colony> bird` to a colony at war or in notice answers with that reason before the 'no birds yet' one: the reason is still true, order of checks left.
- 35. Fixed: carter_busy wording.
- 36. Fixed: 'The carter' and 'colony N' in the post's packet answers are lang keys; the 'colony N' placeholder for a colony that is gone stays in the market, caravan, terms and /war code, where the name is stored or passed on as plain text (a name that no longer exists, rare).
- 37. Fixed: convoy hint shortened and now checked.
- 38. Falconry can be researched before the loft exists in a C3-only build: only an in-between state, the finished 0.4.0 has the loft.
- 39. Escort guards are flagged as on campaign for the trip, which softens the colony as a target while they are away: the plan's design, kept; the changelog could mention it.
- 40. Fixed: no internal chunk labels in the public docs.
- 41. Load cap: see point 32.
- 42. `/caravan send <colony>` without a guards number sends as many guards as the post takes: the spec is silent, a behaviour choice for the owner (listed as a question).
- 43. The convoy hint lives only in convoy.xml as a label (the plan named ConvoyWindow.java too): no defect; its length is now checked by check_fit (and was shortened).
- 44. check_packets, check_views and check_lang need no additions: nothing to do.
- 45. A caravan that finds the receiver at war turns back and delivers the goods at home with a letter: the builder's choice, the plan is silent.
- 46. Fixed: stale Carters line (idle line shown; name and status in two panes).
- 47. Fixed: 'have' text (shortened and checked).
- 48. The bay marking itself dirty with nobody looking: see point 23.
- 49. The default of `/caravan send` guards: see point 42.
- 50. Fixed: as 36.
- 51. Fixed: isCarter Javadoc (nameOf is used).
- 52. A list of things the reviewer verified: no defect.
- 53. Escort walk-out: see point 30.
- 54. Load cap: see point 32.
- 55. Default escort of `/caravan send`: see point 42.
- 56. A colony with more than one Caravan Post uses the highest-level one for destinations, deliveries and commands: a design choice, the plan is silent.
- 57. Goods delivered to a post count as loaded for the receiver's own lines of the same kind: by design, the plan is silent.
- 58. The porch key for another dimension is `<id>@<dimension>`: an extension, not a conflict.
- 59. A carter sent on paper while his chunk is unloaded may reappear when it loads: not seen in the rig, left for the in-game test.
- 60. Escort hold (U1-U3) was fixed in code earlier and is covered by postgate check 5: nothing to do.
- 61. The escort's waits and the packing count against the 1200-tick leaving timeout, so a far-off War Room can lose the guards mid-walk: a known limit, safe (they vanish as they did before); documented here.
- 62. The escort event predicate runs every tick for a hooked guard: cheap and bounded by a weak set; left.
- 63. The carter's resume() returning to DEPARTING is as intended: nothing to do.
- 64. No forbidden names in the added lines: nothing to do.
- 65. Escort walk-out is new behaviour required by the owner's wording: see point 30.
- 66. The escort waits (400 and 200 ticks) were reported to the owner as an FYI: see point 61.

## C2 - the post's blueprints and tools

- 67. Fixed: twin arch wording in the design note.
- 68. The pier banners are full wool blocks and read as loose cubes, not cloth: the post's look is out of scope here; listed for the in-game look.
- 69. Fixed: already gone from tools/caravanpost.py.
- 70. Fixed: unused hut block textures.
- 71. The road render uses angle 340 and pitch 20, not 135/315, and shows a corner of sky: it reads the gate best; kept.
- 72. The hut block render has a date in its name and is 640 px on grey: harmless, left (renaming would be churn).
- 73. Three renders are 935-948 px wide against 'about 1000': acceptable.
- 74. walkcheck treats fence gates as passable for every building: right for MineColonies pathing; `check-all.sh` is green with it.
- 75. The look matches the owner's pick: nothing to do.
- 76. Naming of the textured versus flat renders: the builder's choice, kept.
- 77. Camera angle 'from the road': see point 71.
- 78. Second wagon's orientation and tongues: now checked by check_post (a tongue on every hood).
- 79. The hut block model has no display transform, like the War Room's: kept.
- 80. Fixed: as 67.
- 81. The road render's angle and cut height are disclosed deviations: see point 71.
- 82. Fixed: check_post: see the report (the road's first step in is tested; the cell outside the box cannot be).
- 83. Fixed: as 70.
- 84. Fixed: RACKS comment in caravanpost.py.
- 85. Fixed: PostPrintGate continue on null.
- 86. walkcheck's gate rule: see point 74.
- 87. The dated hut block render: see point 72.
- 88. Eagle counts per level (one eagle at level 2 is a perch only): the Java side reads the same table; kept.
- 89. Fixed: style pack description.
- 90. No rule for the hut block render's name or size: see point 72.
- 91. The stable tag at levels 1 and 2 is an open yard cell: it meets the tag contract.
- 92. `PENDING_HUT_BLOCKS` in build_pack.py is still there for the unregistered-block case; it can go once nothing needs it: left, harmless.
- 93. The wagon geometry (U1) is fixed and checked: nothing to do.
- 94. The tongue mutant is caught by check_post: nothing to do.
- 95. One long prose line in CARAVANPOST-DESIGN.md: cosmetic, left.
- 96. Wagon close-ups meet the size limit: nothing to do.

## C4 - Allies and Market tabs

- 97. Fixed: Market status line.
- 98. Fixed: allies line.
- 99. Fixed: help # wording.
- 100. Fixed: hint switches by mode (the 18 px gap stays).
- 101. Fixed: duplicate empty text.
- 102. Fixed: state line width.
- 103. Both C4 pictures were layout mocks, not captures: still true of the new ones (see docs/screenshots); the in-game test is the real look.
- 104. 'Letters (10)' is tight on its 56 px button (about 52 px of text): by the font's widths it fits; to be glanced at in game.
- 105. Window colours, tab icons and empty-state wording are not in the spec: builder's choice.
- 106. Letter row height (31 px of text) is the builder's choice: five lines fit the longest letters.
- 107. A finished or called-off deal is kept 24 hours and shown red or green: builder's choice, the spec is silent.
- 108. Fixed: as 98.
- 109. Fixed: letter to the asker when a caravan turns back.
- 110. Fixed: stuck trade with both halves packed; a half whose post is gone goes into its warehouse (else the porch), a half on the road still arrives.
- 111. Fixed: inWords from lang keys.
- 112. `endTrade`/`endAsk` also tell the side that just pressed Cancel or Refuse: a harmless duplicate line next to the answer; left.
- 113. The Allies 'detail' pane (120x13 at 0.6, two lines) can need a third line for the longest refusal reasons with a long colony name: check_fit now lays the long reasons out and they fit with the usual names; a very long colony name is a client check.
- 114. The pictures were drawn from the XML: see point 103.
- 115. Packing and dispatch run from the bay's colony tick, which does nothing while the post's chunks are unloaded: the spec's own trigger.
- 116. The C4 gate logs were from before the reviewers' commits: all gates are re-run on the final jar (see the report).
- 117. A commit message says 25 checks, the gate has 24 (now more): history cannot be edited here; no file text is wrong.
- 118. An ally without a built post still gets the call-for-help letter and row (accepting then fails with the reason): builder's choice, spec silent.
- 119. An ask or call for help does not need the asker to own a post: spec silent.
- 120. A robbed trade half counts as done, with no make-up: builder's choice, spec silent.
- 121. A helper who gives up reopens the call with a fresh clock: builder's choice, spec silent.
- 122. A call whose request is filled another way is withdrawn on its own (while the hut is loaded): builder's choice, spec silent.
- 123. A trade with both halves packed carries on if the alliance ends or notice starts, as the spec says nobody can cancel then; the caravans may still set out.
- 124. The packet layout for TRADE_OFFER and HELP_POST: nothing to do (check_packets covers the shape).

## C5 - pigeons and eagles

- 125. Fixed: bird_ready plural.
- 126. Fixed: items list height.
- 127. Fixed: loft status.
- 128. Fixed: bird row text.
- 129. Fixed: changelog pigeon counts.
- 130. The committed bird renders predate the uv fix but show the same flat textures: re-render only if the models change.
- 131. The bird renders read well: nothing to do.
- 132. The flight lasts 100 or 130 ticks, not 60: deliberate, now stated in the changelog's wording of seconds.
- 133. The loft tab icon was only checked enlarged: look at it in the tab strip in game.
- 134. No picture of the Loft tab or the By bird button was required: the Loft tab is now in check_fit; the bay is drawn (see docs/screenshots).
- 135. Flight duration: see point 132.
- 136. A bird's perch without a perch tag uses the top of the hut: reasonable fallback, kept.
- 137. Fixed: wing cadence wording.
- 138. Flight duration against the plan's 60 ticks: see point 132.
- 139. Fixed: as 129.
- 140. Fixed: as 137.
- 141. Fixed: as 125.
- 142. Fixed: bird kind as a lang key.
- 143. Fixed: bob frequency.
- 144. The market's bird skips the in-notice and non-ally checks, like the caravan path: kept, consistent.
- 145. Fixed: shown() removed (the duplicate bird renders stay: removing files is not done here).
- 146. The pigeon's beak is a small mid-grey cube that reads as a speck: a bird model matter, out of scope here.
- 147. Orientation and flight were checked by reading the code, not in a client: in-game test.
- 148. A bird whose sender's post is not loaded at take-off skips the display and rides the clock: kept.
- 149. Per-kind article in bird letters: the kind is now a lang key, so a language can word it; no article logic added.
- 150. A landed bird sits on the perch for 44 ticks: kept.
- 151. A pigeon is about 0.6 blocks across and small at 46 blocks: a look matter for the in-game test.
- 152. A market bird to a colony under notice: see point 144.
- 153. Thieves' pigeonWatch/eagleWatch live in the Thieves repo: out of scope.
- 154. Fixed: bay bottom row on the paper, checked by check_fit.
- 155. check_fit models BlockUI's wrapping and the font from the code's formulas, so it is an approximation: kept as the guard it is; the in-game test is the real look.
- 156. Fixed: the Allies window's Letters page printed a stored key raw (a bird's kind, a deal, 'Millbrook and Farrow'); it now reads a letter as chat does, checked by marketgate and birdgate, and the page is drawn in docs/screenshots.
- 157. Fixed: the Ask-mode picture drew a Give button the window hides; the empty band under Trade and Ask stays (see point 100).

## After the in-game test

- D9d. A trade and a call for help share one counter (every dealing takes the next number of the same sequence), so the first trade of a world with a help call before it reads "#2". A number per kind cannot be derived from what is saved: the dealings are removed when they end, so counting them would renumber a deal under the players' hands. It needs a second counter in the save (an optional key, default "as before"), which is a save-format change; left as it is.
- The convoy, expeditions, walls and War Table windows had the same x 11 start as the Caravan Post's, under the same tab strip, and were moved to x 14 with it; their layouts are checked by `tools/check_fit.py` but have no new picture.
- The caps in a few lines ("a caravan carries up to N stacks", the eagle's stacks) are numbers that are never 1 with the default settings and keep their plain plural.

## After the second in-game test

- E9. The distance to one colony reads differently in the Caravan Post (466), on the War Table (330) and in the Hideout (400 m): each measures from a different building (the post, the War Room, the hideout block). The numbers are left; each is right for the building that shows it.
- E4. The rules, as found in the code: a line is "here" as far as the post's racks hold its kind (the post's goods of one kind go to that kind's lines in the order they were made); a trip takes what is here, never more than the line says, up to the caravan's stacks (a bird's, for a bird); what is not here, or did not fit, stays on the manifest for the next trip, and a new `Load` of the same kind adds to that line. The page counts items, not stacks (32 of 64 bread was "1 of 1 stack here"), "Ready" means the whole manifest is here, and the answers to Load and Send show what is on the manifest.
- E11. Done, not removed: the post records four statistics through MineColonies' own `StatsUtil.trackStat` (ids `caw_caravans_sent`, `caw_birds_sent`, `caw_items_delivered`, `caw_caravans_robbed`), named in the lang file under `com.minecolonies.coremod.gui.townhall.stats.<id>`, the key shape the Stats tab reads. Caravans and birds count when they leave the post, items when they arrive, a robbery when the trip ends robbed.
- The layout pictures `2026-12-11-fix2-bay-mock.png` and `2026-12-11-fix2-windows-mock.png` come from `tools/mock_bay.py` and `tools/mock_fix2.py`. The mock does not wrap a list's empty text (the Walls picture shows it cut at the paper's edge); in the game it wraps, as the tester's shot of the empty Walls tab shows. The Loft picture has no item icons: the eagle's model is wider than its 16 x 16 box, so its label starts at x 42.
