# 08 Acceptance Checklist (run after each prompt; report pass or fail for every line)

## Phase 1 to 3: setup and auth
1. `GET /api/health` works through the Vite proxy.
2. Admin from env logs in and lands on `/admin/forms`. Wrong password shows the same message as an unknown email.
3. A respondent registers, is logged in, and cannot open `/admin/forms` (redirected) or call `/api/forms/overview` (403).
4. Reload the browser: still logged in. Wait for the access token to expire (set 15 s in a test): the next request refreshes silently. Logout, then refresh is rejected.
5. Using an old refresh cookie after rotation returns 401.

## Phase 4 to 5: forms table and import
6. The forms table matches docs/04, shows question and section counts for the displayed version, shows opening dates for scheduled forms and last response activity, uses the title to open Builder or Responses, and has no separate Open, not-responded, not-submitted or completion columns. Each Respondents cell identifies its audience and labels the submitted, in-progress and not-started counts; unrestricted links omit the unknowable not-started count.
7. Importing `sample/QE_Assessment_PreRead_Questionnaire_App_Leads.csv` gives 11 sections, 23 dimensions, 72 questions, 53 mandatory and 18 `SCALE` questions with 1–4 labels plus the configured "Don't know" or "N/A" response; special responses are not scored.
8. A file with a duplicate Q_ID, a missing column, an unknown type and an empty question returns all four errors with rows and columns and saves nothing.
9. A file with semicolons, a BOM and quoted commas imports correctly.

## Phase 6: builder
10. Add, rename, delete, drag-reorder a section, a dimension and a question; reload keeps the order.
11. Changing a type to YES_NO creates Yes and No; to MULTI keeps options; to SHORT removes options. Every dropdown is the custom `.dd` with icons.
12. Mandatory switch, clone (placed right after the original), delete and validation values persist.
13. Dragging animates (rows slide, no jump) and only the handle starts a drag.
   - Save question and Save draft show Saving while pending and confirm only after success. A failed save shows the error without a success message. Add, delete, and reorder show their result in the list.

## Phase 7: publish
14. Publish with zero questions or a choice question with one option returns the 422 problems and the drawer shows them.
15. Publishing returns a link; opening it logged out shows the landing page with the form title.
16. Regenerate makes the old link say "This link is not valid". Expiry in the past is rejected; after the real expiry the landing page says the form closed. Unpublish shows a confirmation in the drawer, marks the link closed, and offers Publish to reopen.
17. Editing a published form creates version + 1 as a draft; existing submissions stay on the old version.

## Phase 8: respondent
18. Start twice returns the same submission. Two different respondents get separate submissions.
19. Answer five questions, reload: answers and dot states are kept. The progress numbers (`8/12 · 4 left`, overall remaining) are correct.
20. Mark for review toggles the warn dot; edits autosave automatically. The legend counts match answered, review and unanswered dots. In MULTI questions, selecting an option labeled `None` clears other selections, and selecting another option clears `None`.
21. "Show all questions in this section" is on by default and lists the whole section; turning it off returns to one question. Clicking any section question dot opens that section and scrolls the target question into view in the question pane in either toggle state. When the active section changes via progress segment, section heading, question dot, or Next/Back, the selected section scrolls to the top of the left index.
22. Submit with a missing mandatory answer is blocked and the review screen lists it. A valid submit shows the done page. Editing after submit works until expiry and is blocked after.
23. All 15 types render and validate per docs/07. Import accepts `Scale N-M` ranges from 1 through 9 with a label for every value; all numeric and configured special scale answers appear horizontally with labels above round clickable controls, and only numeric answers contribute to scores. Two tabs saving the same submission produce a 409 toast, not data loss.

## Phase 9: responses
24. With two submitted respondents, the Respondents table, per-person view, By question expansion and Insights match the database.
25. Insights section and dimension tracks use the reported scale range; imported scales from 1–9 stay within the track and colors follow the rule in docs/07.
26. Wide, long and per-person CSVs open in Excel with correct accents, quoting and a leading `'` on cells beginning with `=`; numeric SCALE answers include their configured label alongside the number in every export format.
   - An autosaved draft appears as In progress with a null score and becomes Incomplete at expiry. Direct detail and per-person export requests return 404 while it is a draft. By question, Insights, and both bulk exports include submitted responses only.

## Phase 10 and final
27. Empty, loading and error states from docs/03 exist.
28. No file outside `frontend/src/styles/design-system.css` defines colors, fonts or shadows; no native `<select>`; no card-like boxed panels.
29. No dependency outside the stack lock in `AGENTS.md`. `./mvnw test` and `npm run build` pass.
30. After respondent login without `returnTo`, My assessments shows only forms assigned to that account, unfinished rows appear before submitted rows, and Start / Continue / Edit response / View response follows form availability and edit settings. A respondent cannot list or start another account's assignment; assigned start is idempotent. Empty and loading states render.
31. Public respondent registration is rejected. An admin can create a respondent and can retrieve the temporary password until the respondent changes it; valid first sign-in requires a new password before normal access, expired passwords are rejected, and admin regeneration revokes old refresh tokens.
   - Active respondents show Reset password. Accounts awaiting a password change show Generate temporary password. Both actions ask for confirmation and issue a temporary password that must be replaced at sign-in.
   - The Respondents table shows the date and time below Active after the respondent sets their password. Signing in again keeps that date. Reset clears it until the next successful password change.
   - Created appears beneath the email. Last sign-in has its own column and shows Never until the respondent first signs in. Generating or revealing a password keeps the table width stable, with overflow scrolling inside the table.
   - After creation, regeneration or reset, the matching row shows a masked temporary password with eye and copy controls and the expiry beneath it. Copy works while masked. Reload keeps the credential controls while a password change is pending. Activation removes the controls and an earlier password-change token cannot be used after a reset. At narrow widths the table scrolls horizontally, Name stays pinned, and Scroll for more disappears at the right edge.
   - Respondent columns fit their headers and values with consistent horizontal padding. Long identities truncate, Actions stays compact, and revealing a password keeps the column width stable.
32. Admin and respondent login routes are distinct and role protected. The Audience workspace searches respondent accounts, adds/removes selected users, preserves assignments, and rejects unknown or non-respondent emails.
33. At 1366×768, 1280×800 and 1024×768 with the browser at 100%, the app uses its 80% layout scale. Page gutters stay aligned, Builder and respondent panes stack before becoming cramped, and wide tables scroll inside their own region when needed. Overlays fill the viewport and splitters follow pointer movement.
   - Tables fill their available width with content-sized columns and consistent horizontal padding. Long questions and answers wrap, and overflow stays within the table, including expanded individual answers.
34. Row Actions open above both tables. Cancel leaves the row unchanged. Archive moves a form to Archived, blocks entry and edits, and leaves owner-only preview and response exports available. Restore moves it back as closed. Disable moves the respondent to Disabled, blocks sign-in and existing access, and preserves assessment history. Re-enable returns the account to Active.
   - The Share link column sits between Expires and Actions. For an open or scheduled form, Copy link copies the same URL shown in Publish. A closed, expired, archived, or unpublished form shows a dash in the Share link column.
   - Last activity reflects a successful builder edit, form update, response save, or submission. An open Forms page refreshes on focus and periodically while visible.
   - Forms search matches titles. Status and audience filters combine with the selected sort. The Status column labels live forms Published and future forms Scheduled. Respondents has its views and filters on the left and name/email search on the right. Account status and sorting apply to the matching rows.
   - Both admin list headers align the create action with the page title. The active view has an accent underline, filter and sort controls use compact icon and text disclosures, and search wraps below the controls on narrow screens.
35. Respondent CSV import accepts documented name/email header aliases and ignores unrelated columns; reports header and row validation errors together with row and column; reports in-file duplicates separately from existing accounts; creates no accounts when any error exists; and on success returns to a table filtered to the imported active accounts, with temporary passwords masked, copyable and expiring at the selected expiry or 7 days after creation if omitted.
36. The Audience tab opens a full-width workspace with searchable available and selected respondent lists, independent scrolling, Add and Remove actions, selected counts, and new selections at the top. Saving replaces the assignment list; an empty selection leaves the form unrestricted. Unsaved changes are identified and confirmed before leaving. The Publish drawer links to Audience and keeps dates and link actions.
37. The Sections label matches the active section strip in type size and tracking. Section code/name and counts remain aligned in the sidebar. Review aligns section names, completion tracks and counts in columns. Each top progress segment shows its section and progress on hover and opens that section on click.

## Phase 11: Insights
1. The Responses page has Respondents, By question and Insights tabs. The version dropdown applies to Insights.
2. Insights uses only submitted responses of the selected version. A draft does not change any number.
3. Overview shows submitted, completion, overall and target; overall matches pooled scoring for the selected version.
4. SCALE details show mean, distribution and counts using the question's configured range, including 1–4 and 1–9.
5. Don't know and N/A are excluded from means and shown as separate counts.
6. MULTI details show per-option count and rate, ranked, with average options per respondent; rates can sum above 100%.
7. Flags follow the configured rules, including boundary values.
8. Every flag shows evidence; displayed percentages include their count denominator.
9. Findings buttons show counts, filter questions, and can be cleared.
10. Priority links open the matching question in By question.
11. Section and dimension scores show a dash when unscored. Dimension rows show question mean range.
12. A non-owner admin receives 404 and a respondent receives 403 from both Insights endpoints.
13. Questions summary returns MULTI distributions; scoring tracks use the form's configured range.
14. Responses UI contains no stray `?` where `·` or `—` belongs.
15. Insights CSV contains the hierarchy and prefixes formula-leading cells with a single quote.
16. Below the minimum respondent count, the notice appears and flags show Low sample.
17. Insights runs a fixed number of repository queries regardless of question count.
18. Repeated analysis of identical input returns identical output.
19. A form with a different scale range and structure works without code changes.
20. Backend tests and frontend production build pass.
21. Selecting a section or dimension opens a response-pattern summary with question-level counts; it does not show scores or classify responses as good or bad. Low-sample context is visible, and unsupported/text question types are not represented as analyzed.
