# 07 API Contract (exact JSON). If docs 05 and 07 disagree, **07 wins**.

Backend DTO fields and frontend usage must match these names exactly (camelCase). Do not rename, add or drop fields without updating this file.

## Conventions
- Base path `/api`. JSON only (except CSV export and CSV upload). Timestamps: ISO-8601 UTC strings, e.g. `"2026-12-31T12:30:00Z"`. Missing values are `null`, never omitted.
- Auth header: `Authorization: Bearer <accessToken>`. Roles: `/api/admin/**`, `/api/forms/**`, `/api/sections/**`, `/api/dimensions/**`, `/api/questions/**` need ADMIN. `/api/respondent/**`, `/api/fill/**`, `/api/submissions/**` need RESPONDENT. `/api/public/**` and listed auth entry points are public; `/api/auth/me` needs any normal access token. `/api/auth/password/first-change` requires the short-lived password-change token.
- Error body for every failure: `{ "status": 400, "message": "text", "fieldErrors": [ { "field": "email", "message": "text" } ] }` (`fieldErrors` may be empty).
- Status codes: 400 invalid input, 401 not logged in or bad token, 403 wrong role or not allowed, 404 not found or not yours, 409 conflict (duplicate email, stale rowVersion), 410 closed or expired, 422 business validation (import, publish, submit), 429 login throttled.
- Enums. `role`: `ADMIN`, `RESPONDENT`. `storedStatus`: `DRAFT`, `SAVED`, `PUBLISHED`, `CLOSED`. `displayStatus`: `DRAFT`, `SAVED`, `PUBLISHED` (not open yet), `OPEN`, `EXPIRED`, `CLOSED`. `submissionStatus`: `DRAFT`, `SUBMITTED`. `answerState`: `ANSWERED`, `REVIEW`.
- `questionType`: `SHORT, LONG, SINGLE, MULTI, DROPDOWN, YES_NO, SCALE, RATING, LIKERT, NPS, RANKING, DATE, TIME, NUMBER, EMAIL`.
- **displayStatus rule:** stored `CLOSED` -> `CLOSED`. Stored `PUBLISHED` -> if now < opensAt `PUBLISHED`, if now > expiresAt `EXPIRED`, else `OPEN`. Otherwise the stored value.

## Auth
`POST /auth/register` is disabled -> 403 `Respondent accounts are created by an admin`.
`POST /auth/login` `{ "email","password" }` -> 200 `{ "accessToken":"...", "user":{ "id":1,"name":"","email":"","role":"ADMIN"|"RESPONDENT" } }` and sets cookie `assay_rt`. A valid temporary password instead returns `{ "mustChangePassword":true,"passwordChangeToken":"...","user":{ "id":1,"name":"","email":"","role":"RESPONDENT" } }` with no normal access token or refresh cookie. The temporary password expires at the account-specific expiry timestamp. 401 message `Invalid email or password` for bad credentials. 429 when throttled.
`POST /auth/password/first-change` (password-change token) `{ "password":"..." }` -> 200 normal login body and sets cookie `assay_rt`. Password min 8 characters. The challenge token expires after 10 minutes and cannot access other API routes. 401 if temporary credentials expired; 403 if the token is not a password-change token.
`POST /auth/refresh` (cookie + header `X-Requested-With: assay`) -> 200 same body. 401 if the cookie token is missing, expired, revoked.
`POST /auth/logout` -> 204 (revokes token, clears cookie). `GET /auth/me` -> `{ "id","name","email","role" }`.

## Admin respondent accounts
`GET /admin/respondents?q=&disabled=false` (ADMIN) -> `[ { "id","name","email","status":"ACTIVE"|"DISABLED","mustChangePassword","temporaryPasswordExpiresAt":null|ts,"activatedAt":null|ts,"createdAt":ts,"lastLoginAt":null|ts,"hasTemporaryPassword":true|false } ]`. Search matches respondent name or normalized email. Set `disabled=true` to list disabled accounts. Admin accounts are excluded. `activatedAt` records when the respondent replaced their temporary password. It clears on reset and is null for accounts whose activation predates tracking. `lastLoginAt` is null until the account first establishes a normal session.
`POST /admin/respondents` `{ "name","email","temporaryPasswordExpiresAt":null|ts }` -> 201 `{ "id","name","email","role":"RESPONDENT","temporaryPassword":"...","temporaryPasswordExpiresAt":"ts" }`. If expiry is omitted or null, the temporary password expires 7 days after creation. Past expiry is rejected.
`POST /admin/respondents/import` multipart (`file`, `temporaryPasswordExpiresAt`: optional ISO timestamp) -> 201 `{ "count":2,"respondents":[ { "id":12,"name":"","email":"" } ] }`. The same expiry is applied to every account in the import; omission defaults to 7 days.
`POST /admin/respondents/{id}/temporary-password` `{ "temporaryPasswordExpiresAt":null|ts }` -> `{ "id","name","email","role":"RESPONDENT","temporaryPassword":"...","temporaryPasswordExpiresAt":"ts" }`. Replaces the password, requires a first-login change, revokes refresh tokens, and defaults to 7 days if omitted.
`GET /admin/respondents/{id}/temporary-password` (ADMIN) -> 200 `{ "temporaryPassword":"...","temporaryPasswordExpiresAt":"ts" }` with `Cache-Control: no-store`. Available for active respondents until they set their own password, including expired credentials. Returns 404 when there is no recoverable password. The list includes availability only. A successful password change clears the encrypted copy, and a reset replaces it and invalidates earlier password-change tokens.
`PUT /admin/respondents/{id}/status` `{ "status":"DISABLED"|"ACTIVE" }` (ADMIN) -> 204. Disabling blocks sign-in and access with an existing bearer token, revokes refresh tokens, and keeps assignments and submissions. Re-enabling restores access. An unavailable respondent or an account already in the requested state returns 404.
`DELETE /admin/respondents/{id}/permanent` -> 204. Permanently deletes only a disabled respondent, its assignments, refresh tokens, submissions, answers, and response history. 404 for an active or unavailable respondent.
`GET /admin/respondents/export/pending-passwords` (ADMIN) -> `text/csv` attachment with UTF-8 BOM and filename `pending-temporary-passwords.csv`. Columns: `S.No,Name,Email,Temporary Password,Expires At,Status`. Include only active respondents with `mustChangePassword=true` and a recoverable temporary password. `Status` is `Pending password change` or `Expired`. Cells are quoted and cells beginning `=`, `+`, `-`, or `@` receive a leading `'`. Response uses `Cache-Control: no-store`.

## Forms
`GET /forms/overview?archived=false` -> array of
`{ "id","title","versionNo","storedStatus","displayStatus","assigned":null|int,"responded":int,"submitted":int,"questionCount":int,"sectionCount":int,"createdAt","archivedAt":null|ts,"lastActivityAt":null|ts,"opensAt":null|ts,"expiresAt":null|ts,"link":null|string }`. Set `archived=true` to list archived forms owned by the caller, with `displayStatus` set to `ARCHIVED`. `link` is available when an open or scheduled form has an active published share link.
`versionNo` is the published version number if any, else the draft's. `questionCount` and `sectionCount` count items in that displayed version. `lastActivityAt` is the latest form creation or update, response save, or submission time. `assigned` is `null` when the form has no assignments. Progress states are computed in the frontend: submitted, in progress (responded minus submitted), and not started (assigned minus responded; unavailable for unrestricted links).
`POST /forms` `{ "title","description" }` -> 201 `{ "id" }` (creates the form, draft version 1, no sections).
`POST /forms/import` multipart (`title`, `file`) -> 201 `{ "id","sections":11,"dimensions":23,"questions":72 }`. On bad file -> 422 `{ "status":422,"message":"Import failed","fieldErrors":[],"importErrors":[ { "row":5,"column":"Response_Type","message":"Unknown type 'Foo'" } ] }` (row = line number in the file, header is row 1). The sample has separate `Evidence` and `Other` dimensions in section K.
`PUT /forms/{id}` `{ "title","description" }` -> 200 `{ "id","title","description" }`. `DELETE /forms/{id}` -> 204. Archives the form, closes its share link, and keeps its versions, assignments, and submissions. The owner can still view and export results.
`POST /forms/{id}/restore` -> 204. Returns an archived form to the active list as `CLOSED`. The owner must publish it again to accept responses.
`POST /forms/{id}/save-draft` -> 200 `{ "storedStatus":"SAVED" }` (if the form is published it stays `PUBLISHED`; the draft version changes are kept).

## Builder
`GET /forms/{id}/builder` -> 200 `Builder`. An active form uses its draft, cloning the published tree if needed. An archived form returns its latest existing version for read-only viewing, with no share link and no draft created.
```
Builder = {
  "form":{ "id","title","description","storedStatus","displayStatus","shareToken":null|"x","link":null|"http://localhost:5173/f/x" },
  "version":{ "id","versionNo","status":"DRAFT"|"PUBLISHED"|"ARCHIVED","opensAt":null|ts,"expiresAt":null|ts,"settings":{ "target":3.0,"allowEditAfterSubmit":true } },
  "sections":[ { "id","code":"A","name","sortOrder",
      "dimensions":[ { "id","name","sortOrder" } ],
      "questions":[ Question ] } ]
}
Question = { "id","externalId":null|"A01","sectionId","dimensionId","text","type","helpText":null|"","mandatory":true,"sortOrder",
  "validation":null|{...},"config":null|{...},
  "options":[ { "id","label","score":null|3,"isNa":false,"sortOrder" } ] }
QuestionInput = { "dimensionId":null|int,"text","type","helpText","mandatory","validation","config",
  "options":[ { "id":null|int,"label","score":null|number,"isNa":false } ] }
```
- `POST /forms/{formId}/sections` `{ "name","code" }` -> 201 Section (empty `dimensions` and `questions`), appended last.
- `PUT /sections/{id}` `{ "name","code" }` -> 200 Section. `DELETE /sections/{id}` -> 204 (deletes its dimensions and questions).
- `POST /sections/{sectionId}/dimensions` `{ "name" }` -> 201 `{ "id","name","sortOrder" }`. `PUT /dimensions/{id}` `{ "name" }` -> 200. `DELETE /dimensions/{id}` -> 204 (deletes its questions).
- `POST /sections/{sectionId}/questions` `QuestionInput` -> 201 Question. If `dimensionId` is null use the section's first dimension; if the section has none, create one named `General`.
- `PUT /questions/{id}` `QuestionInput` (full replace) -> 200 Question. Options with an `id` are updated, options without are inserted, options missing from the list are deleted.
- `POST /questions/{id}/clone` -> 201 Question (placed right after the original, `externalId` null, options copied).
- `DELETE /questions/{id}` -> 204.
- **Order:** `PUT /forms/{formId}/order` `{ "type":"SECTIONS"|"DIMENSIONS"|"QUESTIONS", "parentId":null|int, "ids":[3,1,2] }` -> 204. `parentId` is null for SECTIONS, the section id for DIMENSIONS and QUESTIONS. `ids` must be exactly the current set under that parent, else 400. The server rewrites `sortOrder` as 1, 2, 3...
- Type rules enforced on save: `YES_NO` always has exactly two options `Yes`, `No` (server creates them); `LIKERT` always has five options `Strongly disagree, Disagree, Neutral, Agree, Strongly agree` (no scores); `SINGLE, MULTI, DROPDOWN, RANKING` need at least 2 options to publish; other types have no options.

## validation and config JSON
`validation` keys (all optional; ignore keys that do not apply to the type): `minLength` (int) and `maxLength` (int) for SHORT, LONG, EMAIL; `min`, `max` (numbers) and `integerOnly` (bool) for NUMBER; `minDate`, `maxDate` (`YYYY-MM-DD`) for DATE; `requireComment` (bool) for any type; `emailFormat` (bool, always true for EMAIL).
Builder Validation choices depend on question type: Minimum/Maximum length for SHORT, LONG and EMAIL; Number range for NUMBER; Email format for EMAIL; Date range for DATE; Evidence required (`requireComment`) for any type. Minimum/Maximum length expose editable integer bounds, Number range exposes editable numeric bounds, and Date range exposes Earliest date (`minDate`) and Latest date (`maxDate`). At least one bound is required for ranges; minimum/earliest must not exceed maximum/latest. The server rejects respondent answers outside configured bounds.
`config` keys: `allowDontKnow` (bool, NUMBER) and, for SCALE, `{ "min":1,"max":4,"labels":{"1":"Not in place","2":"Ad hoc","3":"Defined & mostly followed","4":"Optimized & measured"},"specialOptions":[{"value":"DONT_KNOW","label":"Don't know"}] }`. CSV imports accept `Scale N-M` where N and M are whole numbers from 1 through 9 and N < M; options must include one non-empty label for every integer in the declared range. `labels` maps each integer scale value to the text shown above its round selectable control (or the value label when none is provided). `specialOptions` is an optional list of non-numeric answer choices shown in the same horizontal row; supported values are `DONT_KNOW` and `NOT_APPLICABLE`. A special answer is sent in `Answer.text` using its configured `value`; numeric answers are sent in `Answer.number`. Numeric `SCALE` answers are whole numbers within the configured range. RATING is fixed 1 to 5 (stars), NPS fixed 0 to 10.

## How each type is rendered, stored and checked
| Type | Respondent widget | Stored in `answers` | Server checks |
|---|---|---|---|
| SHORT | one-line input | value_text | min/max length |
| LONG | textarea 5 rows | value_text | min/max length |
| SINGLE | `.choice-list` one selectable | selected_option_id | option belongs to question |
| MULTI | `.choice-list` many; an option labeled `None` is mutually exclusive with every other option | answer_options | all options belong to question; `None` cannot be combined with another selection |
| DROPDOWN | `.dd` | selected_option_id | option belongs to question |
| YES_NO | two choices Yes, No | selected_option_id | same |
| SCALE | Horizontal row of numeric and configured special choices; each has its label above a round selectable control | value_number, or value_text with a configured special value | whole number within min..max, or an exact configured special value |
| RATING | `.scale-row` 1..5 with stars | value_number | 1..5 |
| NPS | `.scale-row` 0..10 | value_number | 0..10 |
| LIKERT | five choices | selected_option_id | same |
| RANKING | click options in order, rank number shown in the mark | answer_options with rank_no 1..n | all ranked options valid, no duplicates |
| DATE | date input | value_date | min/max date |
| TIME | time input | value_text `HH:mm` | format |
| NUMBER | number input (+ "Don't know" checkbox if `allowDontKnow`) | value_number, or value_text `DONT_KNOW` | min/max/integerOnly |
| EMAIL | email input | value_text | email format |
Scoring uses `selected_option_id` options that have a `score`, plus numeric `SCALE` answers from `value_number`. `isNa` choice options and configured non-numeric `SCALE` special answers are never scored. MULTI, RANKING, RATING, NPS, NUMBER and text/date/time types are not scored. SCALE question distributions use configured labels for numeric values and configured labels for special answers; average scores include only numeric SCALE answers. In all response CSV exports, a numeric SCALE answer is formatted as `<number> - <configured label>` when a label exists, and as the number alone when it does not.
**Answered** means any of: optionIds not empty, text not empty, number not null, date not null. A comment alone does not count.

## Public and publishing
`GET /public/forms/{token}` (no auth) -> `{ "title","description","displayStatus":"OPEN"|"EXPIRED"|"CLOSED"|"NOT_OPEN","opensAt","expiresAt","requiresInvite":false }`. 404 `This link is not valid` for unknown or regenerated tokens.
`POST /forms/{id}/publish` `{ "opensAt":null|ts,"expiresAt":null|ts }` -> 200 `{ "link","shareToken","versionNo","opensAt","expiresAt","displayStatus" }`. Freezes the draft (previous published version becomes ARCHIVED), creates `shareToken` once (24 random bytes, base64url) and keeps it on later publishes. 422 `{ "status":422,"message":"Cannot publish","fieldErrors":[],"problems":[ { "questionId":12,"message":"At least 2 options required" } ] }` if there are no questions, a choice question has fewer than 2 options, or `expiresAt` is in the past.
`POST /forms/{id}/link/regenerate` -> 200 `{ "link","shareToken" }` (old token stops working, 404).
`POST /forms/{id}/unpublish` -> 204 (stored status `CLOSED`; the link then shows closed). Publishing again reopens it.
`GET /forms/{id}/versions` -> `[ { "versionNo","status","publishedAt","expiresAt","responseCount" } ]`.
Assignments: `GET /forms/{id}/assignments` -> `[ { "email","registered":true,"submissionStatus":null|"DRAFT"|"SUBMITTED" } ]`; `PUT /forms/{id}/assignments` `{ "emails":["a@x.com"] }` -> 200 `{ "count":1 }` (replaces the list; lowercased). Every email must belong to an active RESPONDENT account. When a form has assignments, only those emails can start it (403 `You are not invited to this form.`).

## Respondent
`GET /respondent/assessments` (RESPONDENT) -> array of `{ "formId","title","displayStatus","opensAt":null|ts,"expiresAt":null|ts,"assignedAt":null|ts,"submissionId":null|int,"submissionStatus":null|"DRAFT"|"SUBMITTED","answeredCount","totalCount","submittedAt":null|ts,"lastSavedAt":null|ts,"readOnly","linkActive" }`. Returns the authenticated respondent's assignments and any forms they started or submitted through an unrestricted public link, matched by submission ownership. Assigned and public-link submissions are shown together without duplicates. Forms with no published version or deleted forms are omitted. `assignedAt` is null for a public-link-only submission. `readOnly` follows the submission's version settings and form expiry/closed status. `linkActive` indicates whether the form can still be launched.
`POST /respondent/assessments/{formId}/start` (RESPONDENT) -> `{ "submissionId":5,"status":"DRAFT"|"SUBMITTED" }`. The server requires an assignment for the authenticated respondent and applies the same open, expiry and close checks as link start. 404 if the form is not assigned to the caller or has no active published link; 403 if not open yet; 410 if closed or expired. Starting again returns the respondent's existing submission.
`POST /fill/{token}/start` -> 200 `{ "submissionId":5,"status":"DRAFT" }` (creates or returns the user's single submission for the current published version). Errors: 404 invalid token, 410 `This form closed on <date>.` for expired or closed, 403 `This form opens on <date>.`, 403 invited-only, 403 if the caller is an ADMIN (the landing page tells admins to sign out to answer).
`GET /submissions/{id}` -> 200
```
{ "id":5,"formId":1,"formTitle":"","status":"DRAFT","rowVersion":3,"versionNo":2,"expiresAt":null|ts,"readOnly":false,"allowEdit":true,
  "sections":[ { "id","code","name","questions":[ {
     "id","externalId","dimensionId","dimensionName","text","type","helpText","mandatory","validation","config",
     "options":[ { "id","label","isNa" } ],
     "answer": null | { "questionId","state":"ANSWERED","optionIds":[],"text":null,"number":null,"date":null,"remarks":null } } ] } ] }
```
Scores are never sent to respondents. `readOnly` is true when expired, closed, or submitted with `allowEdit` false. Questions come in section order, then `sortOrder`.
`PUT /submissions/{id}/answers` header `If-Match: "<rowVersion>"`, body `{ "answers":[ Answer, ... ] }` where `Answer = { "questionId","state","optionIds":[],"text":null,"number":null,"date":null,"remarks":null }` -> 200 `{ "rowVersion":4,"lastSavedAt":"ts","answeredCount":17,"totalCount":72 }`.
- Send only changed answers. An answer with no value and state `ANSWERED` deletes the row (unless `remarks` is set). An answer with no value and state `REVIEW` keeps a flag-only row.
- 409 when `If-Match` is stale (client reloads `GET /submissions/{id}`). 410 when expired or closed. 403 when the submission belongs to someone else (return 404 instead). 422 `fieldErrors` with `field` = `answers[n].questionId` for invalid values.
- On a SUBMITTED submission edits are allowed until expiry if `allowEdit`; clearing a mandatory answer is rejected with 422.
`POST /submissions/{id}/submit` -> 200 `{ "status":"SUBMITTED","submittedAt":"ts" }`. 422 `{ "status":422,"message":"Required answers missing","fieldErrors":[],"missing":[ { "questionId":7,"externalId":"B02","reason":"REQUIRED"|"INVALID","message":"" } ] }`.
**Client autosave:** debounce 800 ms, merge changed answers into one request, one request in flight at a time, update `rowVersion` from every response, on 409 show toast `Updated elsewhere. Reloaded.` and reload, on 410 switch to read-only. Edits autosave with state `ANSWERED`; "Mark for review" toggles `REVIEW`. Unanswered questions remain pending until answered. Dot color: `REVIEW` warn, answered accent, otherwise tint; the current question is marked with an accent ring.

## Responses (ADMIN). The Respondents tab includes submissions from all versions. By question and Insights default to the current published version and can select another version. The legacy `/scores` endpoint remains available for pooled score data but is not a Responses tab.
Drafts appear in the Respondents list with progress metadata and a null score. `displayStatus` is `DRAFT` (In progress), `INCOMPLETE` (draft past its version expiry), or `SUBMITTED`. The stored `status` remains `DRAFT` or `SUBMITTED`. Per-person details and exports return 404 for drafts. Question results, scores, and wide and long exports include submitted responses only.
`GET /forms/{id}/responses` -> `{ "form":{ "id","title","versionNo" },"currentVersionId":3,"versions":[ { "id","versionNo","status","publishedAt" } ],"totalQuestions":72,"scoredQuestions":18,"respondents":[ { "submissionId":null|int,"versionId","userId":null|int,"name","email","versionNo","status":"NOT_STARTED"|"DRAFT"|"SUBMITTED"|"INCOMPLETE","displayStatus":"NOT_STARTED"|"DRAFT"|"INCOMPLETE"|"SUBMITTED","isAssigned":boolean,"answeredCount","totalCount","progressPct","score":null|2.85,"submittedAt":null|ts,"lastSavedAt":null|ts } ] }`. Assigned respondents who have no submission appear as `NOT_STARTED` with 0 progress. Existing submissions remain visible and are marked `isAssigned=true` when they belong to a form assignment. `score` is the average of the respondent's scored answers (2 decimals). `totalCount` is calculated from that submission's version.
`GET /forms/{id}/submissions/{sid}` -> `{ "submission":{ "id","name","email","status","versionNo","submittedAt","lastSavedAt","answeredCount","totalCount","score" },"sections":[ { "id","code","name","questions":[ { "id","externalId","dimensionName","text","type","answerText":null|"","score":null|3,"remarks":null|"","state":null|"ANSWERED" } ] } ] }`.
`answerText` format: SINGLE, DROPDOWN, YES_NO, LIKERT = option label; MULTI = labels joined with ` | `; RANKING = `1. A | 2. B`; NUMBER = number or `Don't know`; others the raw value; no answer = `null`.
`GET /forms/{id}/questions/summary?versionId=&sectionId=` (`versionId` defaults to current published, `sectionId` optional) -> `[ { "questionId","externalId","sectionId","sectionCode","sectionName","dimensionName","text","type","answeredCount","distribution":null|[ { "label","count","pct" } ],"avgScore":null|2.9 } ]`. `distribution` is null for text, number, date, time types. For MULTI, each option has a count and `pct = count / answeredCount`; percentages may sum above 100%.
`GET /forms/{id}/questions/{qid}/answers?versionId=` -> `[ { "submissionId","name","email","status","answerText","score","remarks" } ]` (one entry per respondent; `answerText` null if unanswered).
`GET /forms/{id}/scores?versionId=` -> `{ "target":3.0,"overall":null|2.7,"scaleMin":1,"scaleMax":4,"sections":[ { "id","code","name","score":null|2.8,"dimensions":[ { "id","name","score":null|2.6,"scoredQuestions":3 } ] } ],"heat":[ { "questionId","externalId","sectionId","avgScore":null|2.5 } ] }`. `scaleMin` and `scaleMax` are the lowest configured minimum and highest configured maximum among SCALE questions with counted answers; defaults are 1 and 4 when none qualify.
Score row and target positions use the returned scale range: `(score - scaleMin) / (scaleMax - scaleMin) * 100` percent and `(target - scaleMin) / (scaleMax - scaleMin) * 100` respectively, clamped to the 0–100 track. Color: score >= target accent, >= target - 1 warn, below bad. Unscored questions are tint in the heat strip.

`GET /forms/{id}/insights?versionId=` -> deterministic rule-based analysis for submitted responses of the selected version. `versionId` defaults to the current published version, or the latest version when no version is published; a foreign version returns 404. The response has:
- `header`: `versionId`, `versionNo`, `submitted`, `assigned` (`null` when the form has no assignments), `completionPct` (`null` when unassigned), `overall`, `target`, `scaleMin`, `scaleMax`, `smallSample`, `minRespondents`, `ignoredQuestions`.
- `overall`: `score`, `target`, `scoredQuestions`, `questionsAtOrAboveTarget`, `scoredSections`, `sectionsAtOrAboveTarget`, `lowestSection`, `highestSection`.
- `findings`: counts keyed by `GAP`, `STRENGTH`, `SPLIT`, `LOW_CONFIDENCE`, `CONSENSUS`, `NO_CLEAR_STANDARD`, `CHECKBOX_GAP`, `WIDELY_ADOPTED`, `OUTLIER`.
- `sections[]`: `id`, `code`, `name`, pooled `score`, `scoredQuestions`, `belowTargetQuestions`, `flagCounts`, and `dimensions[]` (`id`, `name`, `score`, `scoredQuestions`, `belowTargetQuestions`, `questionMeanMin`, `questionMeanMax`, `flagCounts`).
- `questions[]`: common fields `questionId`, `externalId`, `text`, `type`, `sectionId`, `dimensionId`, `answeredCount`, `skippedCount`, `score` (pooled counted answer score or `null`), and `flags[]` (`code`, `label`, `evidence`, `lowSample`).
  - SCALE: `scale:{min,max}`, `stats:{numericCount,mean,median,sd,topTwoCount,topTwoPct,bottomTwoCount,bottomTwoPct,dontKnowCount,notApplicableCount,dontKnowPct}`, and `distribution[]:{label,value,count,pct}`. Special distribution values have `value:null`.
  - SINGLE, DROPDOWN, YES_NO, LIKERT: `distribution[]:{optionId,label,count,pct}`, `top:{optionId,label,count,pct}|null`; LIKERT additionally returns `agreeCount`, `agreePct`, `disagreeCount`, `disagreePct` only when agreement labels were identified.
  - MULTI: `options[]:{optionId,label,count,pct}` ranked by count descending, and `averageSelected`.
  - NUMBER: `stats:{min,median,mean,max,q1,q3,n}`, `bins[]:{from,to,count}`, and `dontKnowCount` when configured.
  - Missing numeric data is `null`. Percentages use the denominators specified in the Insights implementation spec; every flag includes its evidence.
- `priority`: `weakest`, `strongest`, `discuss`, `lowConfidence`, `checkboxGaps`, and `consensus` lists, each capped at five items with `questionId`, `externalId`, `text`, `value`, and `evidence`.
- `thresholds`: `target`, `strengthTopPct`, `splitSd`, `splitExtremePct`, `lowConfidencePct`, `consensusPct`, `noStandardPct`, `checkboxGapPct`, `adoptedPct`, `outlierIqr`, and `minRespondents`.

Zero submitted responses return the structure with empty flags and priorities and `null` scores. SCALE numeric responses and scored non-N/A choice options contribute to pooled scores; `DONT_KNOW` and `NOT_APPLICABLE` do not. `RATING`, `NPS`, `RANKING`, text, date, and time questions are excluded and counted in `ignoredQuestions`.

`GET /forms/{id}/insights/export?versionId=` -> `text/csv; charset=UTF-8`, UTF-8 BOM, attachment filename `insights-form-{id}-v{versionNo}.csv`. Columns: `Level,Section,Dimension,Q_ID,Question,Type,Answered,Score or mean,Flags,Evidence`. Rows include `OVERALL`, each `SECTION`, each `DIMENSION`, and each included `QUESTION`; at zero submissions only the header and `OVERALL` row are emitted. Flags and evidence are joined with ` | `. Formula-leading cells are prefixed with a single quote.

## Exports (ADMIN). Frontend downloads with Axios `responseType: 'blob'` (the bearer token is required) and a temporary link.
`GET /forms/{id}/export?format=wide|long&versionId=` -> `text/csv; charset=UTF-8`, starts with a BOM, filename `<title-slug>-responses-<format>.csv`. Wide export defaults to the current published version and accepts a selected `versionId`; long export includes all versions.
- **wide** (current published version): `Respondent,Email,Status,Progress %,Score,Submitted at,<Q_ID for each question>`; one row per respondent; each cell is `answerText`.
- **long** (all versions): `Respondent,Email,Status,Q_ID,Section,Dimension,Question,Type,Answer,Score,Comment,Submitted at`; one row per actual submitted answer. Questions and answers are limited to the submitted response's own form version, so a respondent is not duplicated for questions from another version.
`GET /forms/{id}/submissions/{sid}/export` -> per person, filename `<respondent-slug>-response.csv`, columns `Q_ID,Section,Dimension,Question,Type,Answer,Score,Comment`, one row per question (empty answer if unanswered).
All CSV cells are quoted, quotes doubled, and any cell starting with `=`, `+`, `-` or `@` gets a leading `'`. If a question has no `externalId`, use `Q` + id.

When a live draft or submitted response is opened after republishing, the server migrates matching answers to the latest published version. Matching answers are preserved by stable external question ID and matching option label. Removed or type-changed answers are not copied. `GET /submissions/{id}` may return `formUpdated:true`, `publishedVersionId`, and `changes` for live update notification. Autosave and submit return 409 if the submission is still tied to an older published version; submit is blocked until the respondent reloads or opens the latest draft.
