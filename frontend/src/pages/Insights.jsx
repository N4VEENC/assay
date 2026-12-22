import { useEffect, useMemo, useRef, useState } from 'react';
import { api, msg } from '../api';
import { DD, getLayoutScale, toast } from '../components.jsx';
import { countLine, countPct, fmt1, percent } from '../insightsFormat';

const findingOrder = ['GAP', 'STRENGTH', 'SPLIT', 'LOW_CONFIDENCE', 'CONSENSUS', 'NO_CLEAR_STANDARD', 'CHECKBOX_GAP', 'WIDELY_ADOPTED', 'OUTLIER'];
const findingLabels = { GAP: 'Gap', STRENGTH: 'Strength', SPLIT: 'Split opinion', LOW_CONFIDENCE: 'Low confidence', CONSENSUS: 'Consensus', NO_CLEAR_STANDARD: 'No clear standard', CHECKBOX_GAP: 'Gap (checkbox)', WIDELY_ADOPTED: 'Widely adopted', OUTLIER: 'Outlier' };
const tone = { GAP: 'bad', CHECKBOX_GAP: 'bad', SPLIT: 'warn', STRENGTH: 'ok', CONSENSUS: 'ok', WIDELY_ADOPTED: 'ok', LOW_CONFIDENCE: 'info', NO_CLEAR_STANDARD: 'info', OUTLIER: 'info' };
const typeForFilter = (type) => type === 'SCALE' ? 'scale' : type === 'MULTI' ? 'multi' : type === 'NUMBER' ? 'number' : ['SINGLE', 'DROPDOWN', 'YES_NO', 'LIKERT'].includes(type) ? 'single' : 'other';
const ratio = (value, max) => max > 0 ? Math.max(0, Math.min(100, Number(value || 0) * 100 / max)) : 0;
const typeLabels = { SCALE: 'Scale', SINGLE: 'Single choice', DROPDOWN: 'Dropdown', YES_NO: 'Yes / No', LIKERT: 'Likert', MULTI: 'Checkboxes', NUMBER: 'Number' };

function questionPattern(question, consensusPct) {
  if (question.answeredCount === 0) return { kind: 'no-data', label: 'No responses', detail: 'No submitted respondent answered this question.' };
  if (['SCALE', 'SINGLE', 'DROPDOWN', 'YES_NO', 'LIKERT'].includes(question.type)) {
    const distribution = (question.distribution || []).filter((item) => item.count > 0)
      .sort((left, right) => right.count - left.count);
    if (distribution.length === 0) return { kind: 'no-data', label: 'No response breakdown', detail: `${question.answeredCount} answered; no option counts were returned.` };
    const top = distribution[0];
    const second = distribution[1];
    const topPct = top.count * 100 / question.answeredCount;
    const secondPct = second ? second.count * 100 / question.answeredCount : 0;
    const topDetail = `${top.label} · ${countPct(top.count, question.answeredCount)}`;
    const secondDetail = second ? `${second.label} · ${countPct(second.count, question.answeredCount)}` : null;
    if (topPct >= consensusPct) return { kind: 'leader', label: 'Clear leading response', detail: topDetail };
    if (second && topPct >= 25 && secondPct >= 25) return { kind: 'divided', label: 'Responses are divided', detail: [topDetail, secondDetail].join(' · ') };
    return { kind: 'no-leader', label: 'No clear leading response', detail: [topDetail, secondDetail].filter(Boolean).join(' · ') };
  }
  if (question.type === 'MULTI') {
    const options = (question.options || []).filter((item) => item.count > 0)
      .sort((left, right) => right.count - left.count);
    return { kind: 'multi', label: 'Multiple selections', detail: options.length
      ? `Most selected: ${options.slice(0, 2).map((item) => `${item.label} · ${countPct(item.count, question.answeredCount)}`).join(' · ')}`
      : 'No options selected.' };
  }
  if (question.type === 'NUMBER') {
    const stats = question.stats || {};
    const range = stats.min == null || stats.max == null ? 'range unavailable' : `range ${fmt1(stats.min)}–${fmt1(stats.max)}`;
    return { kind: 'numeric', label: 'Numeric responses', detail: `Median ${fmt1(stats.median)} · ${range} · ${stats.n || 0} values` };
  }
  return { kind: 'other', label: typeLabels[question.type] || question.type, detail: `${question.answeredCount} answered.` };
}

function ResponsePatternDialog({ scope, questions, consensusPct, submitted, smallSample, onClose }) {
  const dialog = useRef(null);
  const headingId = 'insight-response-pattern-heading';
  const patterns = questions.map((question) => ({ question, pattern: questionPattern(question, consensusPct) }));
  const categorical = patterns.filter(({ question }) => ['SCALE', 'SINGLE', 'DROPDOWN', 'YES_NO', 'LIKERT'].includes(question.type));
  const leaders = categorical.filter(({ pattern }) => pattern.kind === 'leader').length;
  const divided = categorical.filter(({ pattern }) => pattern.kind === 'divided').length;
  const noLeader = categorical.filter(({ pattern }) => pattern.kind === 'no-leader').length;
  const noData = categorical.filter(({ pattern }) => pattern.kind === 'no-data').length;

  useEffect(() => {
    const element = dialog.current;
    if (scope && element && !element.open) element.showModal();
    else if (!scope && element?.open) element.close();
  }, [scope]);

  return <dialog ref={dialog} className="admin-record-dialog insight-summary-dialog" aria-labelledby={headingId} onCancel={(event) => { event.preventDefault(); onClose(); }}>
    {scope && <>
      <header className="insight-summary-dialog__heading"><div><span className="eyebrow">Response summary</span><h2 id={headingId} className="h3">{scope.title}</h2></div><button type="button" className="link-btn" onClick={onClose}>Close</button></header>
      <div className="insight-summary-dialog__body">
      <p className="muted insight-summary-dialog__note">Response patterns only. No score or good/bad judgment. Text answers and unsupported question types are not summarized.</p>
      <p className="muted insight-summary-dialog__coverage">Based on {submitted} submitted respondents · {questions.length} analyzed questions.{smallSample ? ' Small sample; treat patterns with care.' : ''}</p>
      <section className="insight-summary-rollup" aria-label="Response pattern counts">
        <h3 className="eyebrow">Single response patterns</h3>
        <p>{leaders} clear leader · {divided} divided · {noLeader} no clear leader · {noData} no responses <span className="muted">of {categorical.length} scale or choice questions</span></p>
        <small className="muted">Clear leader: one response has at least {Math.round(consensusPct)}% of answers. Divided: the two most common responses each have at least 25%.</small>
      </section>
      <section className="insight-summary-question-list" aria-label="Question response patterns">
        <h3 className="eyebrow">By question</h3>
        {patterns.length === 0 ? <p className="muted insight-summary-empty">No analyzed questions in this selection.</p> : patterns.map(({ question, pattern }) => <div className="insight-summary-question" key={question.questionId}>
          <div className="insight-summary-question__title"><span className="insight-question-item__id">{question.externalId || `Q${question.questionId}`}</span><b>{question.text}</b><small className="muted">{typeLabels[question.type] || question.type}</small></div>
          <div className={`insight-summary-question__pattern insight-summary-question__pattern--${pattern.kind}`}><b>{pattern.label}</b><span>{pattern.detail}</span></div>
        </div>)}
      </section>
      </div>
    </>}
  </dialog>;
}

function Flags({ flags = [] }) {
  return <span className="insight-flags">{flags.map((flag, index) => <span className={`flag flag--${tone[flag.code] || 'info'}`} key={`${flag.code}-${index}`}>{flag.label}{flag.lowSample ? ' · Low sample' : ''}</span>)}</span>;
}

function Stack({ distribution = [], totalCount }) {
  const colors = ['ok', 'warn', 'info', 'bad', 'muted'];
  const total = distribution.reduce((sum, item) => sum + Number(item.pct || 0), 0);
  return <div className="stack-bar insight-stack" role="img" aria-label="Response distribution">{distribution.map((item, index) => <span key={`${item.label}-${index}`} className={`stack-bar__seg stack-bar__seg--${item.value == null ? 'muted' : colors[index % colors.length]}`} style={{ width: `${totalCount > 0 ? ratio(item.count, totalCount) : ratio(item.pct, total || 100)}%` }} title={`${item.label}: ${item.count}`} />)}</div>;
}

function OptionRespondents({ formId, versionId, question, option }) {
  const [rows, setRows] = useState(null);
  const [loading, setLoading] = useState(true);

  useEffect(() => {
    let live = true;
    setLoading(true);
    api.get(`/forms/${formId}/questions/${question.questionId}/answers`, { params: { versionId } })
      .then((response) => { if (live) setRows(response.data); })
      .catch((error) => { if (live) toast(msg(error)); })
      .finally(() => { if (live) setLoading(false); });
    return () => { live = false; };
  }, [formId, versionId, question.questionId]);

  const matches = (answer) => {
    const text = String(answer.answerText || '').trim();
    if (question.type === 'MULTI') return text.split(' | ').some((part) => part.trim() === String(option.label).trim());
    if (question.type === 'SCALE') {
      if (option.value == null) return text === String(option.label).trim();
      return text === String(option.value) || text === `${option.value} - ${option.label}` || text === String(option.label).trim();
    }
    return text === String(option.label).trim();
  };

  const matchingRows = (rows || []).filter((row) => matches(row));
  return <div className="insight-option-respondents">{loading ? <p className="muted">Loading respondents</p> : matchingRows.length === 0 ? <p className="muted">No submitted respondents selected this option.</p> : <div className="insight-respondent-table-wrap"><table className="table insight-respondent-table"><thead><tr><th>Respondent</th><th>Answer</th><th>Status</th></tr></thead><tbody>{matchingRows.map((row) => <tr key={row.submissionId}><td><span className="table-identity">{row.name}</span><span className="muted mono table-identity">{row.email}</span></td><td className="table-prose">{row.answerText || '—'}{row.remarks ? <small className="muted insight-respondent-remark">{row.remarks}</small> : null}</td><td>{row.status}</td></tr>)}</tbody></table></div>}</div>;
}

export default function Insights({ formId, versionId, onOpenQuestion }) {
  const [data, setData] = useState(null);
  const [loading, setLoading] = useState(true);
  const [section, setSection] = useState('all');
  const [type, setType] = useState('all');
  const [finding, setFinding] = useState(null);
  const [selectedSectionId, setSelectedSectionId] = useState(null);
  const [selectedDimensionId, setSelectedDimensionId] = useState(null);
  const [selectedQuestionId, setSelectedQuestionId] = useState(null);
  const [selectedOptionKey, setSelectedOptionKey] = useState(null);
  const [summaryScope, setSummaryScope] = useState(null);
  const [sectionWidth, setSectionWidth] = useState(360);
  const [questionWidth, setQuestionWidth] = useState(400);

  useEffect(() => {
    let live = true;
    setLoading(true);
    setData(null);
    setFinding(null);
    setSection('all');
    setType('all');
    setSelectedSectionId(null);
    setSelectedDimensionId(null);
    setSelectedQuestionId(null);
    setSelectedOptionKey(null);
    setSummaryScope(null);
    api.get(`/forms/${formId}/insights`, { params: { versionId } })
      .then((response) => { if (live) setData(response.data); })
      .catch((error) => { if (live) toast(msg(error)); })
      .finally(() => { if (live) setLoading(false); });
    return () => { live = false; };
  }, [formId, versionId]);

  const filtered = useMemo(() => (data?.questions || []).filter((question) =>
    (section === 'all' || String(question.sectionId) === section)
    && (type === 'all' || typeForFilter(question.type) === type)
    && (!finding || question.flags?.some((flag) => flag.code === finding))), [data, section, type, finding]);

  if (loading) return <p className="muted insights-loading">Loading</p>;
  if (!data) return null;

  const { header, overall, findings, sections = [], questions = [] } = data;
  const sectionItems = [{ value: 'all', label: 'All sections' }, ...sections.map((item) => ({ value: String(item.id), label: `${item.code ? item.code + ' · ' : ''}${item.name}` }))];
  const typeCounts = questions.reduce((counts, question) => { const key = typeForFilter(question.type); counts[key] = (counts[key] || 0) + 1; return counts; }, {});
  const typeFilters = [['all', 'All'], ['scale', 'Scale'], ['single', 'Single'], ['multi', 'Checkboxes'], ['number', 'Number']];
  const typeItems = typeFilters.filter(([value]) => value === 'all' || typeCounts[value] > 0)
    .map(([value, label]) => ({ value, label: `${label} · ${value === 'all' ? questions.length : typeCounts[value]}` }));
  const findingItems = [
    { value: 'all', label: `All findings · ${Object.values(findings || {}).reduce((sum, count) => sum + Number(count || 0), 0)}` },
    ...findingOrder.filter((code) => findings?.[code] > 0)
      .map((code) => ({ value: code, label: `${findingLabels[code]} · ${findings[code]}` })),
  ];

  const resetFilters = () => { setSection('all'); setType('all'); setFinding(null); setSelectedSectionId(null); setSelectedDimensionId(null); setSelectedQuestionId(null); setSelectedOptionKey(null); };
  const activeSection = sections.find((item) => String(item.id) === String(selectedSectionId));
  const activeDimension = activeSection?.dimensions?.find((item) => String(item.id) === String(selectedDimensionId));
  const sectionQuestions = (sectionId) => filtered.filter((question) => String(question.sectionId) === String(sectionId));
  const dimensionQuestions = (dimensionId) => filtered.filter((question) => String(question.dimensionId) === String(dimensionId));

  let middleQuestions = filtered;
  if (selectedDimensionId) middleQuestions = dimensionQuestions(selectedDimensionId);
  else if (selectedSectionId) middleQuestions = sectionQuestions(selectedSectionId);

  const activeQuestion = middleQuestions.find((item) => String(item.questionId) === String(selectedQuestionId)) || middleQuestions[0];
  const activeIndex = middleQuestions.findIndex((question) => String(question.questionId) === String(activeQuestion?.questionId));
  const previousQuestion = activeIndex > 0 ? middleQuestions[activeIndex - 1] : null;
  const nextQuestion = activeIndex >= 0 && activeIndex < middleQuestions.length - 1 ? middleQuestions[activeIndex + 1] : null;

  const selectSection = (sectionId) => { setSelectedSectionId(sectionId); setSelectedDimensionId(null); setSelectedQuestionId(null); setSelectedOptionKey(null); };
  const selectDimension = (dimensionId) => { setSelectedDimensionId(dimensionId); setSelectedQuestionId(null); setSelectedOptionKey(null); };
  const openSummary = () => {
    if (activeDimension) {
      setSummaryScope({
        title: `${activeDimension.name} · Dimension`,
        questions: questions.filter((question) => String(question.dimensionId) === String(activeDimension.id)),
      });
    } else if (activeSection) {
      setSummaryScope({
        title: `${activeSection.code ? `${activeSection.code} · ` : ''}${activeSection.name} · Section`,
        questions: questions.filter((question) => String(question.sectionId) === String(activeSection.id)),
      });
    }
  };

  const download = async () => {
    try {
      const response = await api.get(`/forms/${formId}/insights/export`, { params: { versionId }, responseType: 'blob' });
      const url = URL.createObjectURL(response.data);
      const link = document.createElement('a');
      link.href = url;
      link.download = `insights-form-${formId}-v${header.versionNo}.csv`;
      link.click();
      setTimeout(() => URL.revokeObjectURL(url), 1000);
      toast('CSV download started');
    } catch (error) { toast(msg(error)); }
  };

  const questionOptions = activeQuestion?.type === 'SCALE' ? (activeQuestion.distribution || [])
    : ['SINGLE', 'DROPDOWN', 'YES_NO', 'LIKERT'].includes(activeQuestion?.type) ? (activeQuestion.distribution || [])
      : activeQuestion?.type === 'MULTI' ? (activeQuestion.options || []) : [];

  const beginSectionResize = (event) => {
    event.preventDefault();
    const start = event.clientX;
    const width = sectionWidth;
    const scale = getLayoutScale();
    document.body.classList.add('is-resizing');
    const move = (pointer) => setSectionWidth(Math.min(400, Math.max(180, width + (pointer.clientX - start) / scale)));
    const end = () => {
      document.removeEventListener('pointermove', move);
      document.removeEventListener('pointerup', end);
      document.body.classList.remove('is-resizing');
    };
    document.addEventListener('pointermove', move);
    document.addEventListener('pointerup', end, { once: true });
  };

  const beginQuestionResize = (event) => {
    event.preventDefault();
    const start = event.clientX;
    const width = questionWidth;
    const scale = getLayoutScale();
    document.body.classList.add('is-resizing');
    const move = (pointer) => setQuestionWidth(Math.min(520, Math.max(220, width + (pointer.clientX - start) / scale)));
    const end = () => {
      document.removeEventListener('pointermove', move);
      document.removeEventListener('pointerup', end);
      document.body.classList.remove('is-resizing');
    };
    document.addEventListener('pointermove', move);
    document.addEventListener('pointerup', end, { once: true });
  };

  return <div className="insights-view">
    <h2 className="eyebrow rule-title">Overview</h2>
    <div className="insights-overview-line">
      <div><span className="eyebrow">Submitted</span><b>{header.assigned == null ? header.submitted : `${header.submitted} of ${header.assigned}`}</b></div>
      <div><span className="eyebrow">Completion</span><b>{header.completionPct == null ? '—' : percent(header.completionPct)}</b></div>
      <div><span className="eyebrow">Overall</span><b>{fmt1(overall.score)}</b></div>
      <div><span className="eyebrow">Target</span><b>{fmt1(overall.target)}</b></div>
      <div><span className="eyebrow">Questions at or above target</span><b>{overall.questionsAtOrAboveTarget} of {overall.scoredQuestions}</b></div>
    </div>

    <section className="insights-block">
      <div className="insights-question-heading"><h2 className="eyebrow rule-title">Findings</h2><button className="link-btn" onClick={download}>Export insights ↓</button></div>
      <div className="insights-filters">
        <label><span className="eyebrow">Section</span><DD value={section} items={sectionItems} onChange={(value) => { setSection(value); setSelectedSectionId(value === 'all' ? null : value); setSelectedDimensionId(null); setSelectedQuestionId(null); setSelectedOptionKey(null); }} /></label>
        <label><span className="eyebrow">Question type</span><DD value={type} items={typeItems} ariaLabel="Filter by question type" onChange={(value) => { setType(value); setSelectedQuestionId(null); setSelectedOptionKey(null); }} /></label>
        <label><span className="eyebrow">Finding</span><DD value={finding || 'all'} items={findingItems} ariaLabel="Filter by finding" onChange={(value) => { setFinding(value === 'all' ? null : value); setSelectedQuestionId(null); setSelectedOptionKey(null); }} /></label>
      </div>

      {header.submitted === 0 ? <p className="muted insights-empty">No submitted responses for this version.</p> : <div className="insight-workspace" style={{ '--insight-section-width': `${sectionWidth}px`, '--insight-question-width': `${questionWidth}px` }}>
        <aside className="insight-index" aria-label="Sections and dimensions">
          <div className="insight-index__heading"><span className="eyebrow">Sections</span><b>{sections.length}</b></div>
          <button type="button" className={`insight-index__all${selectedSectionId === null ? ' is-active' : ''}`} onClick={resetFilters}><span>All questions</span><b>{filtered.length}</b></button>
          <div className="insight-index__scroll">{sections.filter((item) => section === 'all' || String(item.id) === section).map((item) => {
            const count = sectionQuestions(item.id).length;
            if (count === 0 && finding) return null;
            const active = String(selectedSectionId) === String(item.id);
            return <div className="insight-index__section" key={item.id}><button type="button" className={`insight-index__row${active ? ' is-active' : ''}`} aria-current={active ? 'page' : undefined} onClick={() => selectSection(item.id)}><span>{item.code ? `${item.code} · ` : ''}{item.name}</span><b>{count}</b></button>{active && item.dimensions?.map((dimension) => { const dimensionCount = dimensionQuestions(dimension.id).length; if (dimensionCount === 0 && finding) return null; return <button type="button" key={dimension.id} className={`insight-index__dimension${String(selectedDimensionId) === String(dimension.id) ? ' is-active' : ''}`} aria-current={String(selectedDimensionId) === String(dimension.id) ? 'page' : undefined} onClick={() => selectDimension(dimension.id)}><span>{dimension.name}</span><b>{dimensionCount}</b></button>; })}</div>;
          })}</div>
        </aside>

        <div className="insight-splitter" role="separator" aria-orientation="vertical" aria-label="Resize sections pane" aria-valuemin={180} aria-valuemax={400} aria-valuenow={Math.round(sectionWidth)} tabIndex={0} onPointerDown={beginSectionResize} onDoubleClick={() => setSectionWidth(360)} onKeyDown={(event) => { if (event.key === 'ArrowLeft') setSectionWidth((width) => Math.max(180, width - 20)); if (event.key === 'ArrowRight') setSectionWidth((width) => Math.min(400, width + 20)); if (event.key === 'Home') setSectionWidth(360); }}><span /></div>

        <aside className="insight-question-index" aria-label="Questions in selection">
          <div className="insight-question-index__heading"><span className="eyebrow">{activeDimension ? activeDimension.name : activeSection ? `${activeSection.code ? `${activeSection.code} · ` : ''}${activeSection.name}` : 'All questions'}</span><b>{middleQuestions.length}</b>{(activeDimension || activeSection) && <button type="button" className="link-btn insight-summary-trigger" onClick={openSummary}>Summary</button>}</div>
          <div className="insight-question-index__scroll">
            {middleQuestions.length === 0 ? <p className="muted insight-question-empty">No questions match.</p> : middleQuestions.map((question) => {
              const active = String(activeQuestion?.questionId) === String(question.questionId);
              return <button type="button" key={question.questionId} className={`insight-question-item${active ? ' is-active' : ''}`} aria-current={active ? 'page' : undefined} onClick={() => { setSelectedQuestionId(question.questionId); setSelectedOptionKey(null); }}>
                <span className="insight-question-item__id">{question.externalId || `Q${question.questionId}`}</span>
                <span className="insight-question-item__text">{question.text}</span>
                <small className="muted">{question.answeredCount} answered · {(question.flags || []).length} findings</small>
              </button>;
            })}
          </div>
        </aside>

        <div className="insight-splitter" role="separator" aria-orientation="vertical" aria-label="Resize questions pane" aria-valuemin={220} aria-valuemax={520} aria-valuenow={Math.round(questionWidth)} tabIndex={0} onPointerDown={beginQuestionResize} onDoubleClick={() => setQuestionWidth(400)} onKeyDown={(event) => { if (event.key === 'ArrowLeft') setQuestionWidth((width) => Math.max(220, width - 20)); if (event.key === 'ArrowRight') setQuestionWidth((width) => Math.min(520, width + 20)); if (event.key === 'Home') setQuestionWidth(400); }}><span /></div>

        <main className="insight-detail" aria-live="polite">
          {!activeQuestion ? <div className="insight-detail-empty"><h3>Select a question</h3><p className="muted">Choose a question from the middle list to see its evidence and option-level response detail.</p></div> : <>
            <div className="insight-question-detail-heading"><div><span className="eyebrow">{activeQuestion.externalId || `Q${activeQuestion.questionId}`}</span><h3 title={activeQuestion.text}>{activeQuestion.text}</h3></div><button className="link-btn" onClick={() => onOpenQuestion(activeQuestion.questionId)}>Open responses →</button></div>
            <div className="insight-question-nav"><button type="button" disabled={!previousQuestion} onClick={() => { if (previousQuestion) { setSelectedQuestionId(previousQuestion.questionId); setSelectedOptionKey(null); } }}>← {previousQuestion ? previousQuestion.externalId || `Q${previousQuestion.questionId}` : 'Previous'}</button><span>{activeIndex + 1} of {middleQuestions.length}</span><button type="button" disabled={!nextQuestion} onClick={() => { if (nextQuestion) { setSelectedQuestionId(nextQuestion.questionId); setSelectedOptionKey(null); } }}>{nextQuestion ? nextQuestion.externalId || `Q${nextQuestion.questionId}` : 'Next'} →</button></div>
            <p className="muted insight-question-detail-meta">{activeQuestion.answeredCount} answered · {activeQuestion.skippedCount} skipped{activeQuestion.score != null ? ` · Score ${fmt1(activeQuestion.score)}` : ''}</p>
            {(activeQuestion.flags || []).map((flag) => <p className="rule-line" key={flag.code}>{findingLabels[flag.code] || flag.label} · {flag.evidence}{flag.lowSample ? ' · Low sample' : ''}</p>)}

            {activeQuestion.type === 'SCALE' && <div className="insight-scale-detail"><Stack distribution={activeQuestion.distribution} totalCount={activeQuestion.answeredCount} /><p className="muted">{countLine(activeQuestion.distribution)} · Mean {fmt1(activeQuestion.stats?.mean)} · Median {fmt1(activeQuestion.stats?.median)} · SD {fmt1(activeQuestion.stats?.sd)}</p></div>}
            {activeQuestion.type === 'NUMBER' && <p className="muted">Min {fmt1(activeQuestion.stats?.min)} · Median {fmt1(activeQuestion.stats?.median)} · Mean {fmt1(activeQuestion.stats?.mean)} · Max {fmt1(activeQuestion.stats?.max)}</p>}

            {questionOptions.length > 0 && <div className="insight-option-detail"><h4 className="eyebrow">Options</h4>{questionOptions.map((option) => { const key = `${option.optionId ?? option.value ?? option.label}`; const open = selectedOptionKey === key; return <div className="insight-option" key={key}><button type="button" className="insight-option__head" aria-expanded={open} onClick={() => setSelectedOptionKey(open ? null : key)}><span><b>{option.value != null ? `${option.value} · ${option.label}` : option.label}</b><small className="muted">{countPct(option.count, activeQuestion.answeredCount)}</small></span><span className="insight-option__bar"><i style={{ width: `${ratio(option.pct, 100)}%` }} /></span><span className="insight-option__action">{open ? 'Hide respondents' : 'View respondents'} {open ? '−' : '+'}</span></button>{open && <OptionRespondents formId={formId} versionId={versionId} question={activeQuestion} option={option} />}</div>; })}</div>}
            {activeQuestion.type === 'MULTI' && <p className="muted insight-average">Average {fmt1(activeQuestion.averageSelected)} options per respondent</p>}
          </>}
        </main>
      </div>}
    </section>
    <ResponsePatternDialog scope={summaryScope} questions={summaryScope?.questions || []} consensusPct={data.thresholds?.consensusPct ?? 75} submitted={header.submitted} smallSample={header.smallSample} onClose={() => setSummaryScope(null)} />
  </div>;
}
