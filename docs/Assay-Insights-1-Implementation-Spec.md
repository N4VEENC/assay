# Assay Insights: implementation specification (Document 1 of 2)

How to use this pair of documents:

- **This document** says what to build and the exact rules. It is the source of truth for the Insights feature.
- **Document 2 (`Assay-Insights-2-Build-Prompts.md`)** is the step-by-step prompt list for the coding AI. Give the AI both files and the project zip. It runs one step at a time.
- If this document and `docs/07-API-Contract.md` disagree on an existing endpoint, doc 07 wins. For the new Insights endpoints, this document wins until Step 8 copies them into doc 07.
- `AGENTS.md` still applies to everything.

---

## 1. Goal

Give the admin one consolidated view of what the submitted responses say, at four levels:

1. **Overall** assessment
2. **Section**
3. **Dimension**
4. **Question**

Order on the page: **Overview first, then Findings, then Sections and dimensions, then Questions.** The admin should see what matters without scrolling through 60 question rows.

Hard rules for the whole feature:

- No AI, no LLM API, no external service. Every result comes from fixed rules applied to counts. The same answers always give the same result.
- The screen shows facts ("Mean 2.0 · 5 of 20 (25%) rate 3 or 4"), never interpretation sentences ("Automation is weak").
- It must work on any imported form. Nothing may be hard-coded to the sample survey: not the number of questions, sections, scale range, or option labels.

## 2. What is in scope

| Question type | In Insights? | What is shown |
|---|---|---|
| SCALE (min..max from config) | Yes | Mean, median, SD, distribution, top-two and bottom-two shares, Don't know / N/A counts, flags |
| SINGLE, DROPDOWN, YES_NO, LIKERT | Yes | Count and share per option, top option, flags. LIKERT also shows agree vs disagree share |
| MULTI | Yes | Per-option count and rate, ranked, average options picked, flags |
| NUMBER | Yes | Min, median, mean, max, 5-bin distribution, outlier flag |
| SHORT, LONG, EMAIL, DATE, TIME | No | Ignored |
| RATING, NPS, RANKING | No (v1) | Ignored. Counted in `header.ignoredQuestions` |

Phases:

- **MVP (Steps 0 to 8 in Document 2):** everything above, the four levels, findings filter, question explorer, CSV export, small-sample notice.
- **Optional phase 2 (Step 9):** cross-question contradictions from admin-defined question pairs.

Out of scope: any change to `db/schema.sql`, new libraries, charts libraries, AI of any kind, a new page or route (Insights is a tab inside the existing Responses page).

## 3. Confirmed facts about the current code

These were checked in the zip. The AI must re-confirm them in Step 0.

| # | Finding | Where |
|---|---|---|
| F1 | `summary()` counts only `selected_option_id`, `value_number`, `value_text`. MULTI answers are in `answer_options` and get no per-option distribution. | `ResponseController.java`, method `summary` (`GET /questions/summary`) |
| F2 | `summary()` and `scores()` run one answers query per question. | same file, methods `summary`, `scores` |
| F3 | Scores tab places the dot with `(score-1)/8`, a fixed 1 to 9 track. Doc 07 (Responses section, about line 129) specifies the same fixed track. The Importer allows scales anywhere from 1 to 9, and each question stores its real `min`/`max` in `questions.config_json`. | `Responses.jsx` (Scores tab), `docs/07-API-Contract.md`, `Importer.java` (`ScaleDefinition(min,max,labels,specialOptions)`) |
| F4 | `Responses.jsx` contains literal `?` where `·` and `—` were meant, 11 places, for example `Q1 ? text`, `' ? '` as a join separator, and `'?'` as an empty fallback. Careful: `?` is also the ternary operator and `??` is nullish coalescing. Only the literal text characters are wrong. | `Responses.jsx` |
| F5 | `/api/forms/**` is already ADMIN-only in `SecurityConfig`. Ownership uses `Util.ownIncludingArchived(db, fid, auth)` (throws 404 for a non-owner). | `SecurityConfig.java`, `Util.java` |
| F6 | `sample/QE_Assessment_PreRead_Questionnaire_App_Leads.csv` is missing from the zip. Do not rely on it. | n/a |
| F7 | Scoring rule: only scale numeric answers and options with `score IS NOT NULL AND is_na = 0` count toward scores. "Don't know" (`value_text='DONT_KNOW'`) and "N/A" (`NOT_APPLICABLE`) never count. Target comes from `form_versions.settings_json.target`, default 3.0. | docs 02 and 07, `scores()` |
| F8 | Existing tests mock `JdbcTemplate` with `@MockBean` and use `MockMvc` with `jwt()` (see `SecurityRulesTest`). Follow that style for security tests. | `backend/src/test/java/com/assay/` |
| F9 | CSV helpers `line(...)` and `str(...)` already exist in `ResponseController`. Reuse them. Verify that `line` prefixes cells starting with `= + - @` with `'`. If it does not, fix it in the shared helper and add a test. | `ResponseController.java` |

## 4. Data and queries (no schema change)

Tables used: `forms`, `form_versions` (`settings_json`), `sections`, `dimensions`, `questions` (`question_type`, `config_json`, `section_id`, `dimension_id`, `external_id`, `sort_order`), `question_options` (`label`, `score`, `is_na`, `sort_order`), `submissions` (`status`, `form_id`, `version_id`), `answers` (`selected_option_id`, `value_number`, `value_text`, `value_date`), `answer_options` (`answer_id`, `option_id`), `form_assignments` (for `assigned`).

Every query filters `s.form_id=? AND s.version_id=? AND s.status='SUBMITTED'`. All queries are parameterized.

The endpoint runs a **fixed number of queries, never one per question**:

| Query | Returns |
|---|---|
| Q-A structure | sections, dimensions, questions of the version in order (`s.sort_order, q.sort_order`), with `config_json` |
| Q-B options | all `question_options` of the version's questions |
| Q-C choice counts | `question_id, selected_option_id, COUNT(*)` for answers with `selected_option_id` (SINGLE, DROPDOWN, YES_NO, LIKERT) |
| Q-D scale counts | `question_id, value_number, COUNT(*)` for SCALE answers with `value_number` |
| Q-E special counts | `question_id, value_text, COUNT(*)` where `value_text IN ('DONT_KNOW','NOT_APPLICABLE')` (SCALE and NUMBER) |
| Q-F multi counts | `question_id, option_id, COUNT(*)` from `answer_options` joined to answers; plus per question: number of answers with at least one selection |
| Q-G number values | `question_id, value_number` for NUMBER questions (raw list; median and quartiles are computed in Java) |
| Q-H header | submitted count; assigned count (reuse the exact rule `responses()` uses for `assigned`, `null` when the form is open) |

"Answered" for a question means the submission has a value for it (any of selected option, number, text, date, or at least one `answer_options` row). Use the existing `Util.HAS` predicate for this, or an equivalent grouped form of it.

Confirm in `FillController.java` how "Don't know" is stored for SCALE and NUMBER (expected: `value_text` = `DONT_KNOW` / `NOT_APPLICABLE`). If different, follow the code and note it.

## 5. Calculation rules

All percentages shown to the admin are computed from counts. All flag decisions use **exact counts, never rounded percentages**.

**Terms**

- `submitted` = submitted submissions for this version (N).
- `answeredCount` (per question) = respondents who gave any answer, including Don't know and N/A.
- `skippedCount` = `submitted - answeredCount`.
- `numericCount` (SCALE) = answers with a number, excluding Don't know and N/A.

**Denominators**

| Measure | Denominator |
|---|---|
| Option share for SINGLE, DROPDOWN, YES_NO, LIKERT | `answeredCount` |
| MULTI option rate (selected by X of M) | M = `answeredCount` of that question. Rates may add to more than 100% |
| SCALE mean, median, SD, top-two share, bottom-two share, extreme shares | `numericCount` |
| SCALE Don't know / N/A share | `answeredCount` |

**Scale statistics**

- Use the question's configured `min` and `max` (`config_json`). Never assume 1 to 4.
- Mean, median, and standard deviation are computed from numeric answers only. SD is the **population** SD (divide by n), because the respondents are the whole group, not a sample.
- "Top two" = values `max` and `max-1`. "Bottom two" = `min` and `min+1`.
- "Extremes" = the single value `max` and the single value `min`.
- Median of an even count is the average of the two middle values.

**Number statistics**

- Min, median, mean, max over numeric answers.
- Quartiles use the median-of-halves method: Q1 is the median of the lower half, Q3 the median of the upper half; when n is odd, the middle value belongs to neither half.
- 5 bins of equal width: `width = (max - min) / 5`; index = `min(4, floor((v - min) / width))`. If `min == max`, return one bin. Bin edges are returned so the UI can label them.

**Rounding**

- Backend returns means and SD rounded to 2 decimals, percentages to 1 decimal. Flags use unrounded values.
- UI shows means and SD with 1 decimal, percentages as integers, and always shows the count next to a percentage: `15 of 20 (75%)`.

**Boundary helpers (put in `InsightsRules`, take integers, no floating point on percentages)**

- `atLeast(count, n, pct)` is true when `count * 100 >= pct * n`.
- `below(count, n, pct)` is true when `count * 100 < pct * n`.
- `n == 0` returns false for both.

## 6. Settings and thresholds

Stored in `form_versions.settings_json.insights`. Read the JSON, fall back to the default for any missing or invalid key. Do not change `db/schema.sql` and do not write defaults back. The endpoint returns the values it used in `thresholds`.

| Key | Default | Meaning |
|---|---|---|
| `strengthTopPct` | 75 | Strength: top-two share at least this |
| `splitSd` | 1.1 | Split opinion: SD at least this, **for a 4-value scale**. Scaled for other ranges (see 7.1) |
| `splitExtremePct` | 25 | Split opinion: share at `min` AND share at `max` each at least this |
| `lowConfidencePct` | 25 | Low confidence: Don't know share at least this |
| `consensusPct` | 75 | Consensus: top option share at least this |
| `noStandardPct` | 40 | No clear standard: top option share below this |
| `checkboxGapPct` | 25 | Checkbox gap: an option selected by fewer than this |
| `adoptedPct` | 75 | Widely adopted: an option selected by at least this |
| `outlierIqr` | 1.5 | Number outlier fence multiplier |
| `minRespondents` | 10 | Small-sample notice when submitted is below this |
| `pairs` | `[]` | Phase 2 only |
| `contradictionPct` | 25 | Phase 2 only |

`target` stays where it is (`settings_json.target`, default 3.0).

Scaled SD threshold for a scale with values `min..max`: `splitSd * (max - min) / 3`. For 1 to 4 this is exactly 1.1; for 1 to 9 it is about 2.93.

## 7. Flags (rules, not prose)

A question can carry several flags (for example Gap and Split opinion). Each flag is `{ code, label, evidence, lowSample }`. `lowSample` is true when `submitted < minRespondents`.

### 7.1 Rules

| Code | Label | Applies to | Rule |
|---|---|---|---|
| `GAP` | Gap | SCALE | `numericCount > 0` and mean < target |
| `STRENGTH` | Strength | SCALE | mean >= target AND `atLeast(topTwoCount, numericCount, strengthTopPct)` |
| `SPLIT` | Split opinion | SCALE | SD >= scaled `splitSd`, OR (`atLeast(minCount, numericCount, splitExtremePct)` AND `atLeast(maxCount, numericCount, splitExtremePct)`) |
| `LOW_CONFIDENCE` | Low confidence | SCALE, NUMBER | `atLeast(dontKnowCount, answeredCount, lowConfidencePct)` (NUMBER only if the question config has `allowDontKnow`) |
| `CONSENSUS` | Consensus | SINGLE, DROPDOWN, YES_NO, LIKERT | `atLeast(topOptionCount, answeredCount, consensusPct)` |
| `NO_CLEAR_STANDARD` | No clear standard | SINGLE, DROPDOWN | `below(topOptionCount, answeredCount, noStandardPct)` |
| `CHECKBOX_GAP` | Gap (checkbox) | MULTI | `below(optionCount, answeredCount, checkboxGapPct)`. Report the **lowest** option only |
| `WIDELY_ADOPTED` | Widely adopted | MULTI | `atLeast(optionCount, answeredCount, adoptedPct)`. Report **every** option that qualifies |
| `OUTLIER` | Outlier | NUMBER | `n >= 4` and some value is below `Q1 - outlierIqr*IQR` or above `Q3 + outlierIqr*IQR` |

Notes on two deliberate choices:

- **Split opinion uses the extreme values, not the top-two and bottom-two groups.** On a 1 to 4 scale the bottom-two and top-two groups cover every answer, so almost any distribution would qualify (a clear Gap such as 6/9/4/1 would also be "split"). Extremes (share at 1 and share at 4) separate a polarised group from a uniformly low one.
- Strength needs both the mean and the top-two share, so "At target" is never shown without the mean next to it.

Ties for the top option: the first in option `sort_order` wins. For the lowest checkbox option: the first in `sort_order` wins.

### 7.2 Evidence strings (plain facts)

| Code | Format | Example |
|---|---|---|
| GAP | `Mean {mean} · target {target} · {top2} of {n} ({pct}%) rate {max-1} or {max}` | `Mean 2.0 · target 3.0 · 5 of 20 (25%) rate 3 or 4` |
| STRENGTH | `Mean {mean} · {top2} of {n} ({pct}%) rate {max-1} or {max}` | `Mean 3.4 · 18 of 20 (90%) rate 3 or 4` |
| SPLIT | `SD {sd} · {minCount} of {n} ({pct}%) rate {min} · {maxCount} of {n} ({pct}%) rate {max}` | `SD 1.4 · 7 of 20 (35%) rate 1 · 10 of 20 (50%) rate 4` |
| LOW_CONFIDENCE | `Don't know {k} of {answered} ({pct}%) · mean from {numericCount} answers` | `Don't know 6 of 20 (30%) · mean from 14 answers` |
| CONSENSUS | `{label} {k} of {n} ({pct}%)` | `Selenium 15 of 20 (75%)` |
| NO_CLEAR_STANDARD | `Top: {label} {k} of {n} ({pct}%)` | `Top: Cypress 7 of 20 (35%)` |
| CHECKBOX_GAP | `{label} {k} of {n} ({pct}%)` | `Prod-like 2 of 20 (10%)` |
| WIDELY_ADOPTED | `{label} {k} of {n} ({pct}%)` | `Dev 18 of 20 (90%)` |
| OUTLIER | `{k} of {n} far from the rest · median {median} · max {max}` | `1 of 20 far from the rest · median 4 · max 30` |

Flag labels and evidence must not contain marketing text or headlines.

## 8. Roll-ups and lists

### 8.1 Which answers count toward scores

Use exactly the rule the existing `scores()` endpoint uses (F7): SCALE numeric answers, plus choice answers whose option has `score IS NOT NULL AND is_na = 0`. A question is a **scored question** when it has at least one counted answer. The Insights overall, section and dimension scores must equal the Scores tab for the same version.

Overall is computed the same way `scores()` computes it. Check how `scores()` aggregates (pooled values versus mean of means) and copy it. The fixture expectations in this spec assume pooled values; if `scores()` differs, change only the expected numbers in the tests and tell the user.

### 8.2 Dimension and section objects

- `score`: mean of counted answers, or `null` when none. The UI shows a dash for `null`, never 0.
- `scoredQuestions`: number of scored questions.
- `belowTargetQuestions`: number of scored questions with mean < target.
- `questionMeanMin`, `questionMeanMax`: lowest and highest question mean among scored questions (dimension only). A wide range means the average hides a weak question.
- `flagCounts`: number of questions in it per flag code (all question types, including checkbox and single-choice flags).
- A section lists its dimensions.

### 8.3 Overall object

`score`, `target`, `scoredQuestions`, `questionsAtOrAboveTarget`, `scoredSections`, `sectionsAtOrAboveTarget` (sections with a non-null score), and `lowestSection` / `highestSection` as `{ sectionId, code, name, score }` (null if none).

### 8.4 Findings counts

`findings`: count of questions carrying each flag code. The UI shows only codes with a count above 0.

### 8.5 Priority lists

All lists contain `{ questionId, externalId, text, value, evidence }` and are capped at 5.

| List | Content |
|---|---|
| `weakest` | SCALE questions with mean < target, lowest mean first |
| `strongest` | SCALE questions with mean >= target, highest mean first |
| `discuss` | questions with `SPLIT`, largest SD first |
| `lowConfidence` | questions with `LOW_CONFIDENCE`, highest Don't know share first |
| `checkboxGaps` | MULTI questions with `CHECKBOX_GAP`, lowest option rate first |
| `consensus` | questions with `CONSENSUS`, highest share first |

Ties break by `externalId`, then `questionId`. Keep checkbox and single-choice findings in their own lists because they have no mean to rank.

## 9. API contract (add to docs/07 in Step 8)

### 9.1 `GET /api/forms/{fid}/insights?versionId=`

- ADMIN only (existing path rule). Ownership: `Util.ownIncludingArchived`. A non-owner admin gets 404, a respondent gets 403.
- `versionId` optional: default exactly as the neighbouring Responses endpoints do. If given and it does not belong to `fid`, return 404.
- Submitted submissions only. Selected version only.
- Response is a plain JSON map or DTO (never an entity). Field names below are final.

```json
{
  "header": {
    "versionId": 1, "versionNo": 1,
    "submitted": 20, "assigned": 20, "completionPct": 100.0,
    "overall": 2.65, "target": 3.0,
    "smallSample": false, "minRespondents": 10, "ignoredQuestions": 12
  },
  "overall": {
    "score": 2.65, "target": 3.0,
    "scoredQuestions": 4, "questionsAtOrAboveTarget": 1,
    "scoredSections": 3, "sectionsAtOrAboveTarget": 1,
    "lowestSection":  { "sectionId": 12, "code": "C", "name": "Security", "score": 2.36 },
    "highestSection": { "sectionId": 11, "code": "B", "name": "Delivery", "score": 3.4 }
  },
  "findings": { "GAP": 3, "STRENGTH": 1, "SPLIT": 1, "LOW_CONFIDENCE": 1, "CONSENSUS": 1, "NO_CLEAR_STANDARD": 0, "CHECKBOX_GAP": 1, "WIDELY_ADOPTED": 1, "OUTLIER": 1 },
  "sections": [
    { "id": 10, "code": "A", "name": "Test strategy",
      "score": 2.38, "scoredQuestions": 2, "belowTargetQuestions": 2,
      "flagCounts": { "GAP": 2, "SPLIT": 1 },
      "dimensions": [
        { "id": 100, "name": "Automation", "score": 2.38, "scoredQuestions": 2,
          "belowTargetQuestions": 2, "questionMeanMin": 2.0, "questionMeanMax": 2.75,
          "flagCounts": { "GAP": 2, "SPLIT": 1 } }
      ] }
  ],
  "questions": [
    { "questionId": 501, "externalId": "Q12", "text": "Test automation coverage", "type": "SCALE",
      "sectionId": 10, "dimensionId": 100,
      "answeredCount": 20, "skippedCount": 0,
      "scale": { "min": 1, "max": 4 },
      "stats": { "numericCount": 20, "mean": 2.0, "median": 2.0, "sd": 0.84,
                 "topTwoCount": 5, "topTwoPct": 25.0, "bottomTwoCount": 15, "bottomTwoPct": 75.0,
                 "dontKnowCount": 0, "notApplicableCount": 0, "dontKnowPct": 0.0 },
      "distribution": [ { "label": "1", "value": 1, "count": 6, "pct": 30.0 } ],
      "flags": [ { "code": "GAP", "label": "Gap", "evidence": "Mean 2.0 · target 3.0 · 5 of 20 (25%) rate 3 or 4", "lowSample": false } ] }
  ],
  "priority": {
    "weakest": [ { "questionId": 501, "externalId": "Q12", "text": "Test automation coverage", "value": 2.0, "evidence": "Mean 2.0" } ],
    "strongest": [], "discuss": [], "lowConfidence": [], "checkboxGaps": [], "consensus": []
  },
  "thresholds": { "target": 3.0, "strengthTopPct": 75, "splitSd": 1.1, "splitExtremePct": 25, "lowConfidencePct": 25,
                  "consensusPct": 75, "noStandardPct": 40, "checkboxGapPct": 25, "adoptedPct": 75,
                  "outlierIqr": 1.5, "minRespondents": 10 }
}
```

Per-type blocks inside a question:

- SCALE: `scale`, `stats`, `distribution` (one entry per value min..max, plus special entries `Don't know` / `N/A` with `value: null` when their count is above 0).
- SINGLE, DROPDOWN, YES_NO, LIKERT: `distribution[]` of `{ optionId, label, count, pct }` in option order, plus `top: { label, count, pct }`. LIKERT adds `agreePct` and `disagreePct` using option scores or labels, whichever the existing code uses to identify agree/disagree (if none exists, omit the two fields and say so in the report).
- MULTI: `options[]` of `{ optionId, label, count, pct }` ranked by count descending (ties by option order), plus `averageSelected` (total selections / `answeredCount`, 1 decimal).
- NUMBER: `stats` with `min`, `median`, `mean`, `max`, `q1`, `q3`, `n`; `bins[]` of `{ from, to, count }`; `dontKnowCount` when allowed.
- Any `null` numeric means "no data" and the UI shows a dash.

Edge cases:

- 0 submitted: return the structure with zero counts, `score: null`, no flags, empty priority lists. The UI shows "No submitted responses for this version."
- A question with no answers: `answeredCount: 0`, no flags.
- A form with no dimensions or no scored questions: scores are `null`.

### 9.2 `GET /api/forms/{fid}/insights/export?versionId=` (text/csv)

Same checks as 9.1. UTF-8 with BOM, like the existing exports. Header row:

`Level,Section,Dimension,Q_ID,Question,Type,Answered,Score or mean,Flags,Evidence`

Rows: one `OVERALL` row, one `SECTION` row per section, one `DIMENSION` row per dimension, one `QUESTION` row per included question. `Flags` joins flag labels with ` | `; `Evidence` joins evidence strings with ` | `. Every cell that starts with `=`, `+`, `-` or `@` is prefixed with a single quote. Use the existing `line(...)`/`str(...)` helpers (F9).

## 10. Backend design

Layers: Controller → Service → Repository. No entity is returned.

| Class (package `com.assay`) | Responsibility |
|---|---|
| `ResponseController` | Add two thin mappings (`/insights`, `/insights/export`). Call `InsightsService`. No logic. |
| `InsightsService` | Ownership check, version resolution, settings read, calls the repository once, calls the rules, assembles the response and CSV. |
| `InsightsRepository` | Only the grouped queries in section 4. Returns small record types (`QuestionRow`, `OptionRow`, `CountRow`, `ValueRow`, `HeaderRow`). No rules here. |
| `InsightsRules` | **Pure static methods, no DB, no Spring.** Statistics (mean, median, population SD, quartiles, bins), boundary helpers, every flag rule, evidence strings, roll-ups, priority lists. |
| `InsightsThresholds` | Record with defaults and `fromSettings(Map)` that falls back per key. |

Keep these classes package-private like the existing ones. Do not add libraries. Java 21 records are fine.

Fix inside `summary()` (Step 1): add the MULTI per-option distribution (one grouped query before the loop, not per question). For MULTI, `distribution[]` entries are `{label, count, pct}` where `pct = count / answeredCount` (per respondent, may exceed 100% in total). Leave the other branches unchanged.

Fix inside the Scores response (Step 1): add top-level `scaleMin` and `scaleMax` (lowest `min` and highest `max` among scored SCALE questions of the version; default 1 and 4 when there are none). Document it in doc 07.

## 11. Frontend design

Files:

- `frontend/src/pages/Insights.jsx` (new): the Insights tab content.
- `frontend/src/insightsFormat.js` (new): pure helpers (`countPct(k, n)` → `15 of 20 (75%)`, `fmt1`, scale-count line `1:6 · 2:9 · 3:4 · 4:1`).
- `frontend/src/pages/Responses.jsx`: add the fourth tab button **Insights**, render `<Insights formId versionId onOpenQuestion />`, and fix the `?` characters (Step 1).
- `design/design-system.css`: new classes (section 12).

State in `Insights`: `data`, `loading`, `section` (`'all'` or section id), `type` (`'all'`, `'scale'`, `'single'`, `'multi'`, `'number'`), `finding` (`null` or a flag code), `expandedId`. Filters are applied on the client to the already loaded `questions[]`. Refetch only when `versionId` changes.

`onOpenQuestion(questionId)` is passed from `Responses`. It switches to the By question tab, resets its section to all, and expands that question using the existing `toggleQuestion`.

The version dropdown above the tabs already shows for every tab except Respondents, so Insights gets it for free.

### 11.1 Layout, top to bottom

**1. Overview** (`.kv`, the existing pattern)

- Submitted: `20 of 20` (when `assigned` is null: `20`)
- Completion: `100%` (dash when `assigned` is null)
- Overall: `2.65`
- Target: `3.0`
- Questions at or above target: `1 of 4`
- One muted line: `Based on 20 respondents. One person is 5%.` (percentage = 100/N, 1 decimal when needed). When `smallSample`: add `Below {minRespondents} respondents. Flags marked Low sample.`

**2. Findings**

- A row of buttons, one per finding code with count above 0: `Gap 3`, `Strength 1`, `Split opinion 1`, `Low confidence 1`, `Consensus 1`, `Gap (checkbox) 1`, `Widely adopted 1`, `Outlier 1`. Clicking one sets `finding` and filters the question list below; clicking it again, or an `All` button, clears it. The active one is marked with the existing `.is-active` style.
- Under the buttons, the priority lists: Weakest, Strongest, Discuss, Low confidence, Checkbox gaps, Consensus. Each item is a `.link-btn` line: `Q12 · Test automation coverage · Mean 2.0`. Clicking calls `onOpenQuestion`. Empty lists are not shown.

**3. Sections and dimensions**

- One row per section using the existing `.score-row` markup from the Scores tab (read it in `Responses.jsx`): label, track with a target tick, score. The track maps `scale min..max` taken from the response's questions, not 1 to 9. Under the label, a muted line: `2 Gap · 1 Split opinion · 2 of 2 scored questions below target`.
- Clicking a section row expands its dimensions (same row pattern, indented) with the line `range {questionMeanMin} to {questionMeanMax}` and the flag counts. Clicking a section also sets the question list's section filter to that section.
- `score: null` shows `—`.

**4. Questions**

- Filter bar: section `.dd` (`All sections` + each section), type `.seg-tabs` (All, Scale, Single, Checkbox, Number), the active finding as a removable chip, and `Export insights ↓` as a `.link-btn`.
- Compact row per question (use `.is-click`; click toggles expansion): `Q12 · Test automation coverage`, flag label(s), one headline figure (mean for scale, top option and share for single, lowest option for a checkbox gap, median for number), and a small bar (`.stack-bar` for scale and single, option bars for checkbox).
- Expanded detail:
  - SCALE: full `.stack-bar` with a segment for Don't know when present, the count line `1:6 · 2:9 · 3:4 · 4:1`, mean, median, SD, top-two and bottom-two shares with counts, Don't know and N/A counts.
  - SINGLE family: option rows with `count · pct`, top option, LIKERT agree vs disagree.
  - MULTI: one option bar per option, labelled `18 · 90%`, ranked, plus `Average 2.0 options per respondent`.
  - NUMBER: min, median, mean, max, 5 bins as small bars with edge labels.
  - **Rule line**: the flag's evidence string, for example `Mean 2.0 · target 3.0 · 5 of 20 (25%) rate 3 or 4`. This is the exact fact that triggered the flag.
  - Link: `Open responses →` (calls `onOpenQuestion`). This is how the admin sees who answered what, using the existing By question view. No new endpoint is needed.
- Sorting: form order (section, then question order). No other sorting in v1.

**5. Empty and error states**: loading line `Loading`, error through the existing `toast(msg(e))`, zero submissions shows `No submitted responses for this version.`

### 11.2 Copy rules

Short and plain. No sentences like "X sits below target". No exclamation marks. Percentages always have counts. Use `·` as the separator and `—` for no data.

### 11.3 Privacy note

The names of respondents are already visible to the admin in the Respondents tab and in By question. Insights adds no new identity exposure because it links to those views and shows no names itself.

## 12. Design-system additions

Add to `design/design-system.css` only what is missing, in the same flat style, using the existing variables (`--c-ink`, `--c-muted`, `--c-line`, `--c-tint`, `--c-accent`, `--c-warn`, `--c-bad`, `--c-info`, `--s-*`, `--fs-*`). No shadows, gradients, rounded boxes, hard-coded colors or sizes. Then list them in `docs/04-UI-UX-Design-Brief.md` under "Component inventory".

| Class | Purpose |
|---|---|
| `.flag`, `.flag--bad`, `.flag--warn`, `.flag--ok`, `.flag--info` | Small text label in `--fs-xs`, weight 500, colored text only (no background box). Gap = bad, Split opinion = warn, Strength and Consensus and Widely adopted = ok, Low confidence and No clear standard and Outlier = info, Gap (checkbox) = bad |
| `.stack-bar__seg--bad`, `--info`, `--muted` | Extra segment colors next to the existing `--ok` and `--warn` |
| `.finding-list`, `.finding-btn`, `.finding-btn.is-active` | The row of clickable finding counts; looks like the `.seg-tabs` buttons |
| `.insight-q`, `.insight-q__head`, `.insight-q__body` | Compact question row and its expanded body, built from hairline rules and whitespace |
| `.opt-row`, `.opt-row__track`, `.opt-row__fill` | One horizontal option bar: label, track, `count · pct` |
| `.rule-line` | Muted small line for the evidence string |

## 13. Tests

Backend tests go in `backend/src/test/java/com/assay/`. Run with `./mvnw test` (`mvnw.cmd` on Windows). Do not claim a test passes unless it was run.

### 13.1 Test files

| File | Covers |
|---|---|
| `InsightsRulesTest` | Statistics (1 to 4 and 1 to 9 ranges), MULTI counting and rates, Don't know exclusion, every flag at its boundary, number bins and outlier, roll-ups, priority lists |
| `InsightsServiceTest` | Assembly from a mocked repository using the fixture, thresholds from settings and fallback, submitted-only, version scoping |
| `InsightsSecurityTest` | Same style as `SecurityRulesTest`: non-owner admin gets 404, respondent gets 403, unauthenticated gets 401, wrong `versionId` gets 404 |
| `InsightsCsvTest` | Cells starting with `=`, `+`, `-`, `@` are prefixed with `'`; header row; the four levels appear |
| `ResponseSummaryMultiTest` | The `summary()` MULTI fix |

### 13.2 Boundary table (each row needs three cases: just below, exactly at, just above)

| Rule | Just below | At | Just above |
|---|---|---|---|
| Consensus 75% (n=20) | 14 | 15 | 16 |
| No clear standard 40% (n=20) | 7 (flag) | 8 (no flag) | 9 (no flag) |
| Strength top-two 75% (n=20, mean >= target) | 14 (no) | 15 (yes) | 16 (yes) |
| Low confidence 25% (n=20) | 4 (no) | 5 (yes) | 6 (yes) |
| Checkbox gap 25% (n=20) | 4 (flag) | 5 (no flag) | 6 (no flag) |
| Widely adopted 75% (n=20) | 14 (no) | 15 (yes) | 16 (yes) |
| Split by extremes 25% (n=20, SD low) | 4 (no) | 5 (yes) | 6 (yes) |
| Split by SD (1 to 4 scale) | SD 1.09 | SD 1.10 | SD 1.11 |
| Gap: mean vs target 3.0 | 2.99 (gap) | 3.00 (no gap) | 3.01 (no gap) |
| Small sample, minRespondents 10 | 9 (small) | 10 (not small) | 11 (not small) |

Implement the two Split sub-rules as separate functions (`splitBySd`, `splitByExtremes`) and test each on its own, because a distribution that satisfies the extremes rule often also satisfies the SD rule. Also test: SD threshold scaling on a 1 to 9 scale; a scale with fewer than 4 values; `n == 0`; a question nobody answered; Don't know excluded from the mean (Q40 fixture); MULTI rates adding to more than 100%; settings JSON with a missing key and with an invalid value (falls back).

### 13.3 Fixture: 20 respondents (build in code, no CSV file)

Target 3.0, all scales 1 to 4. Counts are per value 1, 2, 3, 4.

| Question | Type | Counts | Expected (derived from the rules above) |
|---|---|---|---|
| Q12 Test automation coverage | SCALE | 6, 9, 4, 1 | mean 2.0, SD 0.84, top-two 5 of 20 (25%). Flags: GAP |
| Q27 Performance testing practice | SCALE | 7, 1, 2, 10 | mean 2.75, SD 1.37, extremes 35% and 50%. Flags: GAP, SPLIT |
| Q31 CI/CD pipeline maturity | SCALE | 0, 2, 8, 10 | mean 3.4, top-two 18 of 20 (90%). Flags: STRENGTH |
| Q40 Security testing practice | SCALE | 3, 5, 4, 2 plus 6 Don't know | numericCount 14, mean 2.36, answeredCount 20, Don't know 6 of 20 (30%). Flags: GAP, LOW_CONFIDENCE |
| Q8 Primary UI test framework | SINGLE | Selenium 15, Playwright 3, Cypress 2 | top Selenium 75%. Flags: CONSENSUS |
| Q15 Environments with refreshed test data | MULTI | Dev 18, QA 14, Staging 6, Prod-like 2 (20 answered) | average selected 2.0. Flags: CHECKBOX_GAP (Prod-like 10%), WIDELY_ADOPTED (Dev 90%) |
| Q18 Days to run regression suite | NUMBER | values 1,1,2,2,2,3,3,3,4,4,4,5,5,6,7,8,9,10,15,30 | min 1, median 4, mean 6.2, max 30, Q1 2.5, Q3 7.5, bins 14, 4, 1, 0, 1. Flags: OUTLIER (30) |

Structure for roll-up tests: Q12 and Q27 in dimension Automation (section A), Q31 in dimension CI/CD (section B), Q40 in dimension Security (section C); Q8, Q15, Q18 in unscored dimensions. Expected, when `scores()` pools values: overall 2.65 (196 over 74 answers), Automation 2.38, CI/CD 3.4, Security 2.36. Priority: weakest Q12, Q40, Q27; strongest Q31; discuss Q27; lowConfidence Q40; checkboxGaps Q15; consensus Q8.

### 13.4 Second fixture (generality)

Build a small second fixture to prove nothing is hard-coded: scale 1 to 9, one section, no dimensions with scored questions, two questions nobody answered, and 0 submitted respondents (empty state). Expected: no exceptions, dashes (`null`) instead of zeros, scaled SD threshold used.

### 13.5 Frontend verification

No frontend test libraries are allowed (stack lock). Run `npm run build` and follow the manual checklist in section 14.

## 14. Acceptance checklist lines to add to docs/08 (Phase 11: Insights)

1. The Responses page has a fourth tab Insights after Scores. The version dropdown applies to it.
2. Insights uses only submitted responses of the selected version. A draft does not change any number.
3. Overview shows submitted, completion, overall and target; the overall equals the Scores tab for the same version.
4. A SCALE question shows mean, distribution and counts using the question's real min and max, on a 1 to 4 form and on a 1 to 9 form.
5. Don't know and N/A are excluded from every mean and shown as their own count.
6. A MULTI question shows per-option count and rate, ranked, with average options per respondent; rates may add to more than 100%.
7. Each flag appears exactly when its rule is true, including at the boundary values in doc section 13.2.
8. Every flag shows its evidence string; every percentage has its count beside it.
9. The Findings buttons show counts and filter the question list; the active filter can be cleared.
10. Priority lists link to the question in the By question tab.
11. Section and dimension scores show a dash when nothing is scored. Dimension rows show the best-to-worst question range.
12. A non-owner admin gets 404 and a respondent gets 403 from both new endpoints.
13. `summary()` now returns a MULTI distribution; the Scores tab track uses the form's real scale range.
14. `Responses.jsx` contains no stray `?` where `·` or `—` belongs.
15. The CSV export contains the four levels and prefixes `=`, `+`, `-`, `@` cells with `'`.
16. With fewer than `minRespondents` submissions the notice appears and flags show Low sample.
17. The endpoint runs a fixed number of queries regardless of question count.
18. The same answers always give the same output (run the endpoint twice and compare).
19. A second form with a different structure works without code changes.
20. `./mvnw test` and `npm run build` both pass.

## 15. Assumptions and known limits

- Split opinion uses extremes (section 7.1). This differs from the first draft of the rule on purpose.
- Fixture numbers above were checked by hand: Q27 SD is 1.37 (population), so its evidence line reads `SD 1.4`; Q27 and Q40 carry GAP in addition to their other flag because their means are below 3.0.
- Strongest and weakest rank SCALE questions only. Single-choice and checkbox findings have their own lists.
- With around 20 respondents one person is 5%. The UI states the respondent count and shows counts with percentages; it does not imply precision.
- RATING, NPS and RANKING are ignored in v1.
- Insights never explains why. It shows what, how many, and which rule fired.

## 16. Optional phase 2: cross-question contradictions (Step 9)

Admin lists question pairs in `settings_json.insights.pairs`, using `externalId`: `[{"a":"Q12","b":"Q31"}]`. A contradiction for a pair is a respondent who rated one question in the top group and the other in the bottom group (top group = values `max-1..max`, bottom group = `min..min+1`, both directions counted). Flag `CONTRADICTION` when `atLeast(count, bothAnswered, contradictionPct)`. Evidence: `{count} of {n} ({pct}%) rate Q31 high and Q12 low`. This needs one extra query that returns `submission_id, question_id, value_number` for the questions named in the pairs only. The result goes in `contradictions[]` in the response and as a block under the Findings section. It is deterministic, and it only works for pairs the admin chooses, since the system cannot know which questions are related.
