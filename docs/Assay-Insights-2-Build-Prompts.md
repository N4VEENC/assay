# Assay Insights: step-by-step build prompts (Document 2 of 2)

## How to use this

1. Give the AI three things: `assay-main.zip`, `Assay-Insights-1-Implementation-Spec.md` (the spec), and this file.
2. Paste the **Master prompt** below once, at the start of the session.
3. Then paste **one step at a time**. Do not paste the next step until the AI has reported on the current one and you have checked it.
4. Each step ends with a report. If a step fails, ask the AI to fix it before moving on.

Spec section numbers are written as "spec §N".

---

## Master prompt (paste once, first)

```
You are adding a rule-based "Insights" tab to the Assay app. I uploaded assay-main.zip. I also uploaded the spec (Assay-Insights-1-Implementation-Spec.md). The spec is the source of truth for this feature. If it disagrees with docs/07-API-Contract.md about an existing endpoint, docs/07 wins.

Before anything else, read in this order: AGENTS.md, docs/01-PRD.md to docs/08-Acceptance-Checklist.md, then the spec.

Rules that apply to every step:
1. Hard requirement: no AI, no LLM API, no external service. Every result comes from fixed rules applied to counts. The same answers must always give the same result.
2. Follow AGENTS.md: stack lock (no new libraries), design lock (only design/design-system.css, no cards, no shadows, no gradients, no rounded boxes, no hard-coded colors or sizes, dropdowns use the custom .dd component), layers Controller -> Service -> Repository, no entities returned, parameterized SQL only, UTC times, do not change db/schema.sql.
3. Work only on the step I give you. Do not start the next step.
4. Make small, reviewable changes. Do not rewrite code that the step does not touch.
5. If a requirement is unclear, choose the simplest option that matches the existing code, and list the assumption in your report. Do not ask me many questions.
6. Do not claim a test or build passes unless you ran it. Show the command and the result. If you could not run something (for example no MySQL), say so plainly.
7. Never invent numbers, file names or results. If you are not sure, read the code or say you are not sure.
8. At the end of every step give me this report:
   - Files changed (list)
   - How to run
   - How to test
   - Test and build results (actual output summary)
   - What is not done
   - Assumptions you made
   - The lines of docs/08-Acceptance-Checklist.md (and the Insights lines in spec §14) that apply to this step, each marked PASS or FAIL
9. Stop after the report and wait for me to say "next".

Reply "ready" when you have read the files. Do not write code yet.
```

---

## Step 0: Read and confirm (no code changes)

```
Step 0: read the project and confirm what the spec says about the current code. Do not change any file.

Do this:
1. Extract the zip. Read AGENTS.md, docs 01 to 08, and the spec.
2. Confirm each finding F1 to F9 in spec §3 against the real code. For each, say CONFIRMED or DIFFERENT and give the file and method name. If DIFFERENT, say what the code really does.
3. Answer these questions from the code (short answers, with file and method):
   a. How does summary() / scores() resolve the default version when versionId is missing?
   b. How does the /responses endpoint compute "assigned" (and when is it null)?
   c. How does scores() compute "overall": pooled answer values or mean of means?
   d. How is "Don't know" / "N/A" stored for SCALE and for NUMBER (value_text values)? Where in FillController?
   e. Does the CSV helper line(...) already prefix cells starting with = + - @ with a single quote?
   f. How are LIKERT options identified as agree or disagree (labels, scores, or config)?
   g. What does the Scores tab markup look like (the .score-row and track elements) so the new section rows can reuse it?
4. Run the baseline: in backend run ./mvnw test (mvnw.cmd on Windows); in frontend run npm ci then npm run build. Report the results exactly. If something cannot run in your environment, say why.
5. List every assumption you will need, as a numbered list.

Done when: all of the above is answered, no file was changed.
```

---

## Step 1: Fix the existing bugs

```
Step 1: fix three existing bugs and one doc line. Spec §3 (F1, F3, F4) and §10 (fixes inside summary() and Scores).

A. MULTI distribution in ResponseController.summary()
- Add a per-option distribution for MULTI questions. Use ONE grouped query before the per-question loop (join answer_options -> answers -> submissions -> question_options, filtered s.form_id=? AND s.version_id=? AND s.status='SUBMITTED', grouped by question and option). Do not add a query per question.
- Each MULTI distribution entry is {label, count, pct}. pct is per respondent: count / answeredCount, rounded the same way the existing code rounds. Totals may exceed 100%.
- Keep the existing answeredCount for MULTI as it is.
- Do not change the other branches of summary().

B. Scores tab track uses the real scale range
- In scores(), add top-level scaleMin and scaleMax: the lowest min and the highest max among the SCALE questions that have counted answers (read them from questions.config_json). Default to 1 and 4 when there are none.
- In Responses.jsx (Scores tab), replace the fixed (score-1)/8 and (target-1)/8 with (score-scaleMin)/(scaleMax-scaleMin) for the dot and the target tick. Clamp to 0..100.
- Update docs/07-API-Contract.md: the /scores response gets scaleMin and scaleMax, and the track rule text changes from the fixed 1 to 9 track to the form's scale range. Keep the color rule.

C. Corrupted characters in Responses.jsx
- Replace literal "?" that stand for a separator or an empty value: "Q1 ? text" -> "Q1 · text", join(' ? ') -> join(' · '), the '?' empty fallbacks -> '—'.
- Be careful: do NOT touch "?" used as the ternary operator or "??" nullish coalescing. After editing, list every line you changed.
- Run: grep for " ? " and "'?'" afterwards and show the remaining matches so I can confirm they are all real ternaries.

D. Tests
- Add backend/src/test/java/com/assay/ResponseSummaryMultiTest.java (style like the existing tests, mock JdbcTemplate). Cover: MULTI counting per option, rate per respondent, totals above 100%, a MULTI question nobody answered.

Run ./mvnw test and npm run build. 

Done when: the MULTI distribution is returned, the Scores track uses the real range, no stray "?" characters remain, doc 07 is updated, tests and build pass.
```

---

## Step 2: The rules engine (pure code, no database)

```
Step 2: build the pure rules engine. Spec §5 (calculation rules), §6 (thresholds), §7 (flags), §8 (roll-ups and lists). No database, no Spring, no controller in this step.

Create in backend/src/main/java/com/assay/:
- InsightsThresholds: a record with the defaults from spec §6 and a static fromSettings(Map<String,Object> insightsSettings, double target) that falls back per key when a key is missing or invalid. Percent thresholds are numbers 0 to 100.
- InsightsRules: package-private final class with pure static methods:
  1. Boundary helpers atLeast(count, n, pct) and below(count, n, pct) using integer or BigDecimal math, never floating point on percentages. n == 0 returns false.
  2. Statistics: mean, median, population standard deviation, quartiles (median of halves), 5 equal-width bins (spec §5). Scale stats use the question's min and max, never 1 to 4.
  3. Flag rules exactly as spec §7.1: GAP, STRENGTH, SPLIT (as two separate methods splitBySd and splitByExtremes, combined with OR), LOW_CONFIDENCE, CONSENSUS, NO_CLEAR_STANDARD, CHECKBOX_GAP (lowest option only), WIDELY_ADOPTED (every qualifying option), OUTLIER. Scaled SD threshold = splitSd * (max - min) / 3.
  4. Evidence strings exactly as spec §7.2.
  5. Roll-ups: overall, section, dimension objects and the findings counts (spec §8.2 to §8.4), and the priority lists with the tie-break rules (spec §8.5). A level with nothing scored returns null, never 0.
- Use small Java records for the input and output of these methods (for example QuestionInput with type, scale min/max, counts, and option counts). Keep them package-private.

Tests: backend/src/test/java/com/assay/InsightsRulesTest.java. Build the 20-respondent fixture from spec §13.3 in code (no CSV file), plus the second fixture from §13.4. Cover everything listed in spec §13.1 and §13.2: statistics on 1 to 4 and 1 to 9 ranges, MULTI counting, Don't know excluded from means, every flag at just below / exactly at / just above its boundary, number bins and outlier (expected bins 14, 4, 1, 0, 1), roll-ups, priority lists, thresholds fallback. The expected values in the fixture table must be asserted exactly. If you believe an expected value in the spec is wrong, STOP, show your calculation, and tell me instead of changing the test to match your code.

Run ./mvnw test.

Done when: all new tests pass, the existing tests still pass, and no class in this step touches JdbcTemplate or Spring.
```

---

## Step 3: Repository, service and the insights endpoint

```
Step 3: build the backend endpoint. Spec §4 (queries), §9.1 (contract), §10 (classes). Use the rules engine from Step 2.

Create:
- InsightsRepository: only the grouped queries in spec §4 (Q-A to Q-H). A fixed number of queries per request, never one per question. All parameterized, all filtered by s.form_id, s.version_id and s.status='SUBMITTED'. It returns small records and contains no rules.
- InsightsService: (1) Util.ownIncludingArchived ownership check, (2) resolve the version exactly like neighbouring endpoints (answer 3a from Step 0); if versionId is given and does not belong to the form, throw Util.err(404, ...), (3) read form_versions.settings_json for target and the "insights" object, (4) call the repository, (5) call InsightsRules, (6) assemble the response exactly as in spec §9.1, with field names unchanged.
- In ResponseController add: GET /insights?versionId= that only calls InsightsService. No logic in the controller.

Rules:
- Roll-up scores must use the same inclusion rule as scores() (spec §8.1). Add a test that the overall equals what scores() would give for the same data, or explain how you verified it.
- Include thresholds actually used in the response.
- Zero submitted returns the empty structure from spec §9.1 (edge cases), not an error.
- Do not add the export endpoint yet.

Tests:
- InsightsServiceTest: mock InsightsRepository, use the fixture, assert the response shape and the expected values from spec §13.3, thresholds from settings and fallback, submitted-only and version scoping (assert the SQL parameters or the filters your repository applies).
- InsightsSecurityTest (style of SecurityRulesTest): non-owner admin gets 404, respondent gets 403, unauthenticated gets 401, wrong versionId gets 404.
- Add a test or a log assertion that the number of repository queries does not grow with the number of questions.

Run ./mvnw test. If you can start the app with MySQL, call the endpoint once and show a trimmed real response. If you cannot, say so plainly.

Done when: the endpoint returns the spec §9.1 shape for the fixture, security rules hold, and tests pass.
```

---

## Step 4: Frontend shell, design-system classes, Overview and Findings

```
Step 4: add the Insights tab with the Overview and Findings blocks. Spec §11 (blocks 1 and 2), §11.2, §12. Only these two blocks in this step.

1. design/design-system.css: add the classes listed in spec §12 that this step needs (.flag and its modifiers, .finding-list, .finding-btn, .rule-line). Same flat style, existing CSS variables only, no shadows, gradients, rounded boxes or hard-coded colors. Then list them in docs/04-UI-UX-Design-Brief.md under "Component inventory".
2. frontend/src/insightsFormat.js: pure helpers countPct(k, n) -> "15 of 20 (75%)", fmt1(x) (one decimal, dash for null), and a one-person-percent helper.
3. frontend/src/pages/Insights.jsx: default export Insights({ formId, versionId, onOpenQuestion }). Fetch GET /forms/{id}/insights?versionId=. Refetch only when versionId changes. Loading text "Loading", errors through the existing toast(msg(e)). Zero submitted shows "No submitted responses for this version."
4. frontend/src/pages/Responses.jsx: add the fourth seg-tab "Insights" after Scores, render <Insights .../>, and pass onOpenQuestion (it switches to the By question tab, resets that tab's section to all, and expands the question with the existing toggleQuestion). The version dropdown already shows for non-Respondents tabs; check it works.
5. Overview (.kv): Submitted ("20 of 20", or "20" when assigned is null), Completion (dash when assigned is null), Overall, Target, "Questions at or above target" ("1 of 4"). Then one muted line "Based on N respondents. One person is X%." and, when smallSample, "Below {minRespondents} respondents. Flags marked Low sample."
6. Findings: a row of .finding-btn buttons, one per flag code with count above 0, labels from spec §11.1 (Gap, Strength, Split opinion, Low confidence, Consensus, No clear standard, Gap (checkbox), Widely adopted, Outlier). Clicking sets a "finding" state (no list to filter yet; the state will be used in Step 6) and marks the button .is-active; clicking again clears it. Under the buttons show the priority lists (Weakest, Strongest, Discuss, Low confidence, Checkbox gaps, Consensus) as .link-btn lines "Q12 · Test automation coverage · Mean 2.0"; click calls onOpenQuestion. Hide empty lists.

Rules: no hard-coded colors, sizes or fonts in JSX. Use ·, and — for no data. Text is short and plain, no sentences like "X sits below target".

Run npm run build. Then give me a manual check list and mark each item PASS or FAIL from what you could actually verify (for example by reading the rendered markup or running the dev server). If you could not open the browser, say so.

Done when: the Insights tab renders Overview and Findings from the real endpoint, build passes, and the design lock is respected.
```

---

## Step 5: Sections and dimensions

```
Step 5: add block 3, Sections and dimensions. Spec §11.1 block 3. Only this block.

- One row per section using the existing .score-row markup from the Scores tab (reuse it; read how Scores builds the track and the target tick). The track maps the form's real scale range (use scaleMin and scaleMax added in Step 1 if the Insights response does not carry the range; if it does not, add scaleMin and scaleMax to the insights header in the backend and to spec §9.1 and tell me).
- Under each section label, one muted line of facts: "2 Gap · 1 Split opinion · 2 of 2 scored questions below target". Use flagCounts and belowTargetQuestions.
- Clicking a section row expands its dimensions (same row pattern, indented), each with the line "range {questionMeanMin} to {questionMeanMax}" and its flag counts. Clicking a section also sets a "section" state (used by the question list in Step 6).
- score null shows "—", never 0.

Run npm run build. Give the manual check list with PASS or FAIL.

Done when: sections and dimensions render with dashes for unscored levels, the range line shows on dimensions, and the design lock holds.
```

---

## Step 6: Question explorer

```
Step 6: add block 4, the question explorer. Spec §11.1 block 4 and §12 (remaining classes). Only this block.

1. design-system.css: add the remaining classes from spec §12 (.insight-q, .opt-row and its parts, .stack-bar__seg--bad/--info/--muted). List them in docs/04.
2. Filter bar: section .dd (All sections + each section; also set by clicking a section row from Step 5), type .seg-tabs (All, Scale, Single, Checkbox, Number), the active finding shown as a removable chip, and a placeholder area for the export button (added in Step 7). All filtering is on the client using the already loaded questions[].
3. Compact row per question, using .is-click: "Q12 · Test automation coverage", flag label(s) with the .flag classes, one headline figure (mean for SCALE, top option and share for the single family, lowest option for a checkbox gap, median for NUMBER), and a small bar (.stack-bar for scale and single, .opt-row for checkbox).
4. Expanded detail (click toggles one row at a time):
   - SCALE: full stack bar with a Don't know segment when present, the count line "1:6 · 2:9 · 3:4 · 4:1", mean, median, SD, top-two and bottom-two shares with counts, Don't know and N/A counts.
   - SINGLE, DROPDOWN, YES_NO, LIKERT: option rows "label · count · pct", top option; LIKERT agree vs disagree when the response has them.
   - MULTI: one option bar per option labelled "18 · 90%", ranked, plus "Average 2.0 options per respondent".
   - NUMBER: min, median, mean, max, and 5 bins with edge labels.
   - The rule line: each flag's evidence string, shown with .rule-line.
   - A link "Open responses →" that calls onOpenQuestion.
5. Show counts next to every percentage. No decorative text.

Run npm run build. Give the manual check list with PASS or FAIL, covering: each question type renders, a form with a 1 to 9 scale renders its real range, a question nobody answered renders without errors, filters combine (section + type + finding).

Done when: all four question families render, filters work together, and the design lock holds.
```

---

## Step 7: CSV export

```
Step 7: add the CSV export. Spec §9.2.

Backend:
- Add GET /insights/export?versionId= to ResponseController (thin), implemented in InsightsService. Same ownership and version checks as /insights. UTF-8 with BOM like the existing exports. Content-Disposition attachment.
- Header row: Level,Section,Dimension,Q_ID,Question,Type,Answered,Score or mean,Flags,Evidence. Rows: OVERALL, one SECTION per section, one DIMENSION per dimension, one QUESTION per included question. Flags and Evidence join with " | ".
- Reuse the existing line(...)/str(...) helpers. Confirm (answer 3e from Step 0) that every cell starting with =, +, - or @ is prefixed with a single quote. If the helper does not do this, fix it in the shared helper and make sure the existing exports still behave.

Frontend:
- Add "Export insights ↓" as a .link-btn in the filter bar. Use the existing download pattern from Responses.jsx (Axios responseType 'blob' and a temporary link). File name: insights-form-{id}-v{versionNo}.csv.

Tests: InsightsCsvTest. Cover: formula prefixing for each of = + - @ in a question text, the header row, all four levels present, a zero-submitted export (headers and an OVERALL row only), and security (non-owner 404, respondent 403).

Run ./mvnw test and npm run build.

Done when: the button downloads a CSV with the four levels, dangerous cells are prefixed, and tests pass.
```

---

## Step 8: Docs, generality check and the full acceptance run

```
Step 8: finish the documentation, prove it works on a different form, and run the full checklist.

1. docs/07-API-Contract.md: add GET /forms/{id}/insights and GET /forms/{id}/insights/export under the Responses section, with the exact field names from the final implementation (not from the spec if they differ; tell me what differs). Also record the /questions/summary MULTI distribution and the /scores scaleMin/scaleMax changes from Step 1.
2. docs/04-UI-UX-Design-Brief.md: make sure every new class is listed and add an "Insights tab" entry to Screen specifications (layout order from spec §11.1).
3. docs/08-Acceptance-Checklist.md: add a "Phase 11: Insights" section using the 20 lines in spec §14.
4. Generality check: using the second fixture from spec §13.4 (1 to 9 scale, no scored dimensions, unanswered questions, zero respondents), confirm through tests that nothing is hard-coded to the sample form. Also test a form with only SINGLE and MULTI questions (no scale at all): overall, section and dimension scores must be null and flags for those question types must still appear.
5. Determinism: add a test that computes the insights twice from the same input and asserts the two results are equal.
6. Run the full suite: ./mvnw test and npm run build. Report real results.
7. Run every line in spec §14 and mark each PASS or FAIL with the evidence (test name, command output, or code location). Mark a line FAIL or "not verified" if you could not check it. Do not mark PASS from reading code alone when a test could prove it.
8. List everything not done and every assumption.

Done when: docs are updated, all tests and the build pass, and the checklist is complete with honest marks.
```

---

## Step 9 (optional): Cross-question contradictions

Run this only if you want it. Spec §16.

```
Step 9 (optional): add cross-question contradictions. Spec §16.

- Read settings_json.insights.pairs (list of {"a": externalId, "b": externalId}) and contradictionPct (default 25). Ignore pairs that name an unknown question or a non-SCALE question, and report ignored pairs in the response as "ignoredPairs".
- Add one repository query that returns submission_id, question_id, value_number for the questions named in the pairs only (submitted, selected version, numeric answers only).
- Rule in InsightsRules: for each pair, among respondents who answered both with a number, count those with one question in the top group (max-1..max) and the other in the bottom group (min..min+1), in either direction. Flag CONTRADICTION when atLeast(count, bothAnswered, contradictionPct). Evidence: "{count} of {n} ({pct}%) rate Q31 high and Q12 low". Return contradictions[] with the pair, counts and evidence.
- Frontend: a small block under Findings listing contradictions as .link-btn lines that open the first question of the pair. Add "Contradiction" to the finding buttons with the same filter behaviour (it filters to the two questions of the pair).
- Tests: just below, exactly at and just above the threshold, a pair with an unknown question, and a respondent who skipped one of the two.
- Update spec-derived docs (doc 07, doc 04, doc 08).

Done when: pairs configured in settings produce contradictions, bad pairs are ignored and reported, tests and build pass.
```

---

## If the AI goes off track

Paste one of these:

- **It changed something it should not have:** `Revert the changes outside this step. List the files you touched and why.`
- **It claims a pass without running anything:** `Run the command now and paste the real output summary. If you cannot run it, say so.`
- **It added a library or broke the design lock:** `Remove it. AGENTS.md has a stack lock and a design lock. Use only existing classes or add a class to design-system.css and list it in docs/04.`
- **It shows interpretation text ("X is weak"):** `Replace it with facts only: counts, mean, percentage with its count, and the rule's evidence string.`
- **It hard-coded the sample form (1 to 4, 60 questions, Q12):** `Read the min and max from the question's config_json and the structure from the database. Add a test with a 1 to 9 scale.`
