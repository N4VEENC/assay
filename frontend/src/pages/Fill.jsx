import { useEffect, useLayoutEffect, useRef, useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import { api, msg } from '../api';
import { useAuth } from '../auth.jsx';
import { getLayoutScale, Switch, toast } from '../components.jsx';

const CHOICE = ['SINGLE', 'YES_NO', 'LIKERT', 'DROPDOWN', 'MULTI', 'RANKING'];
const DEFAULT_INDEX_WIDTH = 400;
const isNoneOption = (label) => /^none(?:\b|$)/i.test(label?.trim() || '');
const has = (a) => !!a && ((a.optionIds?.length ?? 0) > 0 || (a.text ?? '').trim() !== '' || (a.number !== null && a.number !== undefined && a.number !== '') || !!a.date);

export default function Fill() {
  const { id } = useParams();
  const { user, logout } = useAuth();
  const [d, setD] = useState(null);
  const [ans, setAns] = useState({});
  const [cur, setCur] = useState(0);
  const [all, setAll] = useState(true);
  const [mode, setMode] = useState('ask');
  const [indexWidth, setIndexWidth] = useState(DEFAULT_INDEX_WIDTH);
  const [err, setErr] = useState('');
  const [loadError, setLoadError] = useState('');
  const [saved, setSaved] = useState('Draft saved');
  const updateKey = `assay-form-updated-${id}`;
  const navigationEntry = performance.getEntriesByType?.('navigation')?.[0];
  if (navigationEntry?.type === 'reload') sessionStorage.removeItem(updateKey);
  const [updateNoticeVisible, setUpdateNoticeVisible] = useState(() => sessionStorage.getItem(updateKey) === 'true');
  const editingSubmittedRef = useRef(false);
  const rv = useRef(0), dirty = useRef({}), timer = useRef(), busy = useRef(false), questionScroll = useRef(null);
  const questionBlocks = useRef(new Map()), scrollTarget = useRef(null);
  const sectionIndexScroll = useRef(null), sectionItems = useRef(new Map()), lastScrolledSection = useRef(null);
  const [scrollRequest, setScrollRequest] = useState(0);

  const load = async () => {
    try {
      const { data } = await api.get('/submissions/' + id);
      rv.current = data.rowVersion; setD(data); setLoadError('');
      if (data.formUpdated) {
        setUpdateNoticeVisible(true);
        sessionStorage.setItem(updateKey, 'true');
      }
      const m = {}; data.sections.forEach((s) => s.questions.forEach((q) => { if (q.answer) m[q.id] = q.answer; }));
      setAns(m);
      if (data.status === 'SUBMITTED' && !editingSubmittedRef.current) setMode((x) => (x === 'ask' ? 'done' : x));
    } catch (e) { const message=msg(e); setLoadError(message); toast(message); }
  };
  useEffect(() => {
    load();
    const timer = setInterval(() => { if (!document.hidden) load(); }, 30000);
    const refresh = () => { if (!document.hidden) load(); };
    window.addEventListener('focus', refresh);
    return () => { clearInterval(timer); window.removeEventListener('focus', refresh); };
  }, [id]);

  useLayoutEffect(() => {
    if (mode !== 'ask' || !scrollTarget.current) return;
    const container = questionScroll.current;
    const target = questionBlocks.current.get(scrollTarget.current);
    if (!container || !target) return;
    const containerTop = container.getBoundingClientRect().top;
    const targetTop = target.getBoundingClientRect().top;
    const layoutDistance = (targetTop - containerTop) / getLayoutScale();
    container.scrollTo({ top: Math.max(0, container.scrollTop + layoutDistance), behavior: 'smooth' });
    scrollTarget.current = null;
  }, [scrollRequest, cur, all, mode]);

  useLayoutEffect(() => {
    if (!d || mode === 'done') return;
    const activeSectionId = Q[cur]?.sec.id;
    if (activeSectionId == null || lastScrolledSection.current === activeSectionId) return;
    const container = sectionIndexScroll.current;
    const target = sectionItems.current.get(activeSectionId);
    if (!container || !target) return;
    const containerTop = container.getBoundingClientRect().top;
    const targetTop = target.getBoundingClientRect().top;
    const layoutDistance = (targetTop - containerTop) / getLayoutScale();
    container.scrollTo({ top: Math.max(0, container.scrollTop + layoutDistance), behavior: 'smooth' });
    lastScrolledSection.current = activeSectionId;
  }, [cur, d, mode]);

  const flush = async () => {
    if (busy.current) {
      await new Promise((resolve) => setTimeout(resolve, 400));
      return flush();
    }
    const batch = Object.values(dirty.current);
    if (!batch.length) return true;
    dirty.current = {}; busy.current = true;
    try {
      const r = await api.put(`/submissions/${id}/answers`, { answers: batch }, { headers: { 'If-Match': String(rv.current) } });
      rv.current = r.data.rowVersion; setSaved(Object.keys(dirty.current).length ? 'Saving' : 'Draft saved'); busy.current=false; return true;
    } catch (e) {
      busy.current=false; setSaved('Save failed');
      if (e.response?.status === 409) { setUpdateNoticeVisible(true); sessionStorage.setItem(updateKey, 'true'); toast(msg(e)); await load(); return false; }
      const m = e.response?.data?.missing;
      if (m?.length) { setCur(Math.max(0, Q.findIndex((x) => x.id === m[0].questionId))); setMode('ask'); setErr('Required answers are missing.'); } else { toast(msg(e)); await load(); }
      return false;
    }
  };

  if (!d) return <div className="page"><p className="muted">{loadError ? 'Could not open response' : 'Loading'}</p>{loadError && <p className="error-text">{loadError}</p>}</div>;
  const Q = d.sections.flatMap((s) => s.questions.map((q) => ({ ...q, sec: s })));
  const st = (q) => { const a = ans[q.id]; return a?.state === 'REVIEW' ? 'review' : has(a) ? 'done' : 'pend'; };
  const done = Q.filter((q) => has(ans[q.id])).length;
  const first = (s) => Q.findIndex((x) => x.sec.id === s.id);

  const set = (q, p) => {
    const a = { questionId: q.id, state: 'ANSWERED', optionIds: [], text: null, number: null, date: null, remarks: null, ...ans[q.id], ...p };
    setAns((x) => ({ ...x, [q.id]: a })); dirty.current[q.id] = a; setSaved('Saving');
    clearTimeout(timer.current); timer.current = setTimeout(flush, 800);
  };
  const flag = (q, s) => set(q, { state: ans[q.id]?.state === s ? 'ANSWERED' : s });
  const pick = (q, o) => {
    const a = ans[q.id]?.optionIds || [];
    if (q.type === 'MULTI') {
      const noneOption = (q.options || []).find((option) => isNoneOption(option.label));
      if (noneOption?.id === o.id) set(q, { optionIds: a.includes(o.id) ? a.filter((x) => x !== o.id) : [o.id] });
      else set(q, { optionIds: a.includes(o.id) ? a.filter((x) => x !== o.id && x !== noneOption?.id) : [...a.filter((x) => x !== noneOption?.id), o.id] });
    }
    else if (q.type === 'RANKING') set(q, { optionIds: a.includes(o.id) ? a.filter((x) => x !== o.id) : [...a, o.id] });
    else set(q, { optionIds: [o.id] });
  };
  const beginIndexResize = (e) => {
    e.preventDefault();
    const start = e.clientX, width = indexWidth;
    const scale = getLayoutScale();
    document.body.classList.add('is-resizing');
    const move = (event) => setIndexWidth(Math.min(520, Math.max(240, width + (event.clientX - start) / scale)));
    const end = () => { document.removeEventListener('pointermove', move); document.removeEventListener('pointerup', end); document.body.classList.remove('is-resizing'); };
    document.addEventListener('pointermove', move);
    document.addEventListener('pointerup', end, { once: true });
  };

  const widget = (q) => {
    const a = ans[q.id] || {};
    if (CHOICE.includes(q.type)) return (
      <div className="choice-list">{q.options.map((o) => {
        const i = (a.optionIds || []).indexOf(o.id), on = i >= 0;
        const shapeClass = q.type === 'MULTI' ? ' choice--multi' : q.type === 'RANKING' ? ' choice--ranking' : '';
        return <button key={o.id} type="button" aria-pressed={on} className={'choice' + shapeClass + (on ? ' is-selected' : '')} onClick={() => pick(q, o)}><span className="choice__mark" aria-hidden="true">{q.type === 'RANKING' && on ? i + 1 : ''}</span>{o.label}</button>;
      })}</div>
    );
    if (['SCALE', 'RATING', 'NPS'].includes(q.type)) {
      const lo = q.type === 'NPS' ? 0 : q.type === 'SCALE' ? Number(q.config?.min ?? 1) : 1, hi = q.type === 'NPS' ? 10 : q.type === 'SCALE' ? Number(q.config?.max ?? 5) : 5;
      const labels = q.config?.labels || {};
      const specialOptions = q.type === 'SCALE' && Array.isArray(q.config?.specialOptions) ? q.config.specialOptions : [];
      if (q.type === 'SCALE') {
        const options = [
          ...Array.from({ length: Math.max(0, hi - lo + 1) }, (_, index) => {
            const value = lo + index;
            return { key: `scale-${value}`, label: labels[String(value)] || `Value ${value}`, value, selected: a.number !== null && a.number !== undefined && Number(a.number) === value };
          }),
          ...specialOptions.map((option) => {
            const initials = option.label.trim().split(/\s+/).slice(0, 2).map((word) => word[0] || '').join('').toUpperCase();
            const symbol = option.value === 'DONT_KNOW' ? '?' : option.value === 'NOT_APPLICABLE' ? '—' : initials || '•';
            return { key: `special-${option.value}`, label: option.label, value: option.value, symbol, selected: a.text === option.value };
          }),
        ];
        return <div className="scale-options" role="group" aria-label="Scale response options">
          {options.map((option) => <div className="scale-option" key={option.key}>
            <span className="scale-option__label">{option.label}</span>
            <button type="button" className={'scale-option__button' + (option.selected ? ' is-selected' : '')} aria-label={`${typeof option.value === 'number' ? option.value + ', ' : ''}${option.label}`} aria-pressed={option.selected} disabled={d.readOnly} onClick={() => set(q, typeof option.value === 'number' ? { number: option.value, text: null } : { number: null, text: option.value })}>
              {typeof option.value === 'number' ? option.value : option.symbol}
            </button>
          </div>)}
        </div>;
      }
      return <>
        <div className="scale-row" style={{ gridTemplateColumns: `repeat(${hi - lo + 1}, minmax(0, 1fr))` }}>
          {Array.from({ length: hi - lo + 1 }, (_, k) => k + lo).map((n) => <button key={n} type="button" aria-pressed={a.number !== null && a.number !== undefined && Number(a.number) === n} disabled={d.readOnly} className={'choice' + (a.number !== null && a.number !== undefined && Number(a.number) === n ? ' is-selected' : '')} onClick={() => set(q, { number: n, text: null })}>
            <span className="scale-value">{n}</span>
          </button>)}
        </div>
      </>;
    }
    if (q.type === 'LONG') return <textarea className="long-answer-input" rows={6} placeholder="Type your answer here…" value={a.text ?? ''} onChange={(e) => set(q, { text: e.target.value })} />;
    if (q.type === 'NUMBER') {
      const dontKnow = a.text === 'DONT_KNOW';
      const min = q.validation?.min;
      const max = q.validation?.max;
      const range = min != null && max != null ? `${min} to ${max}` : min != null ? `Minimum ${min}` : max != null ? `Maximum ${max}` : 'Any number';
      return <div className="number-answer-control">
        <input
          className="number-answer-input"
          type="number"
          min={min ?? undefined}
          max={max ?? undefined}
          step={q.validation?.integerOnly ? 1 : 'any'}
          placeholder="Enter a number"
          value={dontKnow ? '' : (a.number ?? '')}
          disabled={dontKnow || d.readOnly}
          onChange={(e) => { const v = e.target.value; set(q, { number: v === '' ? null : v, text: null }); }}
        />
        <div className="number-answer-meta"><span>{range}</span>{q.validation?.integerOnly && <span>Whole number</span>}</div>
        {q.config?.allowDontKnow && <label className="checkbox-row"><input type="checkbox" checked={dontKnow} disabled={d.readOnly} onChange={(e) => set(q, e.target.checked ? { number: null, text: 'DONT_KNOW' } : { number: null, text: null })}/><span>Don't know</span></label>}
      </div>;
    }
    const t = { DATE: 'date', TIME: 'time', EMAIL: 'email' }[q.type] || 'text';
    const placeholder = q.type === 'EMAIL' ? 'Enter your email address' : q.type === 'DATE' ? 'Choose a date' : q.type === 'TIME' ? 'Choose a time' : 'Type your answer here…';
    const val = q.type === 'DATE' ? (a.date ?? '') : (a.text ?? '');
    return <input className={q.type==='SHORT'?'short-answer-input':''} type={t} placeholder={placeholder} value={val} onChange={(e) => { const v = e.target.value; set(q, q.type === 'DATE' ? { date: v || null } : { text: v }); }} />;
  };

  const block = (q, small) => {
    const a = ans[q.id] || {};
    return (
      <div ref={(element) => { if (element) questionBlocks.current.set(q.id, element); else questionBlocks.current.delete(q.id); }} className={'question-block'+(d.readOnly?' is-read-only':'')} key={q.id}>
        <div className="question-context"><span className="dimension-label">{q.dimensionName}</span><span className="eyebrow">{q.externalId || q.id}</span></div>
        <p className={'question-text' + (small ? ' question-text--sm' : '')}>{q.text}{q.mandatory && <em> *</em>}</p>
        {q.helpText && <p className="muted">Evidence: {q.helpText}</p>}
        {q.type === 'MULTI' && <span className="choice-help-badge">More than one option can be selected</span>}
        {widget(q)}
        <div className="comment-field"><label className="field-label">Optional comment</label>
          <textarea className="comment-input" rows={2} placeholder="Add a comment if needed" value={a.remarks ?? ''} onChange={(e) => set(q, { remarks: e.target.value })} />
        </div>
        <div className="question-actions">
          <button className={'question-state-btn question-state-btn--review'+(a.state==='REVIEW'?' is-active':'')} onClick={() => flag(q, 'REVIEW')}><i aria-hidden="true"/>{a.state === 'REVIEW' ? 'Marked for review' : 'Mark for review'}</button>
        </div>
      </div>
    );
  };

  const top = (
    <div className="topbar">
      <div className="brand">assay<i>.</i></div><Link className="topbar__tab" to="/">My assessments</Link><span className="spacer" />
      <span className={'save-state'+(saved==='Saving'?' is-saving':saved==='Save failed'?' is-failed':'')} aria-live="polite"><i aria-hidden="true"/>{saved}</span><span className="eyebrow">{user?.name}</span>
      <button className="link-btn" onClick={logout}>Sign out</button>
    </div>
  );

  const updateNotice = updateNoticeVisible ? (
    <div className="form-update-notice" role="alert" aria-live="assertive">
      <div>
        <b>This form was updated</b>
        <p className="muted">Reload to use the latest published version. Answers already saved remain available.</p>
      </div>
      <button className="link-btn" onClick={() => { sessionStorage.removeItem(updateKey); window.location.reload(); }}>Reload form →</button>
    </div>
  ) : null;

  if (mode === 'done') return (
    <>{top}<div className="page">{updateNotice}
      <span className="eyebrow">Submitted · version {d.versionNo}</span>
      <p className="question-text">Thank you. Your response is submitted.</p>
      {!d.readOnly && <button className="btn-solid" onClick={() => { editingSubmittedRef.current=true; setMode('ask'); setCur(0); }}>Edit my response</button>}
    </div></>
  );

  const secState = d.sections.map((s) => { const qs = Q.filter((x) => x.sec.id === s.id); return { s, qs, k: qs.filter((x) => has(ans[x.id])).length }; });
  const current = Q[cur];
  const cnt = (k) => Q.filter((q) => st(q) === k).length;

  const progress = (
    <>
      <div className="progress-line"><span className="progress-label">Overall progress</span><span className="progress-count"><b>{done}/{Q.length}</b> answered <i/> <b>{Q.length - done}</b> remaining</span></div>
      <div className="progress-seg">{secState.map(({ s, qs, k }) => (
        <button type="button" key={s.id} disabled={!qs.length}
          className={'progress-seg__seg' + (mode === 'ask' && current?.sec.id === s.id ? ' is-current' : '')}
          title={`${s.name} · ${k}/${qs.length} answered`}
          aria-label={`Open ${s.name}: ${k} of ${qs.length} answered, ${qs.length - k} remaining`}
          onClick={() => { if (qs.length) { setMode('ask'); setCur(first(s)); setErr(''); questionScroll.current?.scrollTo({ top: 0 }); } }}>
          <span className="progress-seg__fill" style={{ width: (qs.length ? (k / qs.length) * 100 : 0) + '%' }} />
        </button>
      ))}</div>
    </>
  );

  const index = (
    <>
      <p className="section-index-label">Sections</p>
      <div className="section-index-scroll" ref={sectionIndexScroll}>{secState.map(({ s, qs, k }) => (
        <div ref={(element) => { if (element) sectionItems.current.set(s.id, element); else sectionItems.current.delete(s.id); }} key={s.id} className={'index__item' + (mode === 'ask' && current?.sec.id === s.id ? ' is-current' : '')}>
          <button className="index__head" onClick={() => { setMode('ask'); setCur(Math.max(0, first(s))); }}>
            <span>{s.code ? s.code + ' · ' : ''}{s.name}</span><span className="index__count"><b>{k}/{qs.length}</b><small>{qs.length - k} left</small></span>
          </button>
          <div className="dot-matrix">{qs.map((q) => <button type="button" key={q.id} title={q.externalId || q.text} aria-label={`Open question ${q.externalId || q.text}`} className={'dot-matrix__dot is-' + st(q) + (mode === 'ask' && current?.id === q.id ? ' is-current' : '')} onClick={() => { scrollTarget.current = q.id; setMode('ask'); setCur(Q.indexOf(q)); setErr(''); setScrollRequest((request) => request + 1); }} />)}</div>
        </div>
      ))}</div>
      <div className="legend">{[['done', 'Answered'], ['review', 'Review'], ['pend', 'Unanswered']].map(([k, n]) => <span key={k}><i className={'is-' + k} />{n} <b>{cnt(k)}</b></span>)}</div>
    </>
  );

  const next = () => {
    if (all) {
      const qs = Q.filter((x) => x.sec.id === current.sec.id);
      if (qs.some((x) => x.mandatory && !has(ans[x.id]))) { setErr('Answer the required questions (*) first.'); return; }
      setErr(''); const last = qs[qs.length - 1]; const i = Q.indexOf(last) + 1;
      if (i >= Q.length) setMode('review'); else setCur(i);
    } else {
      if (current.mandatory && !has(ans[current.id])) { setErr('This question is required.'); return; }
      setErr('');
      if (cur === Q.length - 1) setMode('review'); else setCur(cur + 1);
    }
    questionScroll.current?.scrollTo({ top: 0, behavior: 'smooth' });
  };
  const back = () => { setErr(''); if (all) { const i = first(current.sec) - 1; if (i >= 0) setCur(first(Q[i].sec)); } else if (cur > 0) setCur(cur - 1); questionScroll.current?.scrollTo({ top: 0, behavior: 'smooth' }); };

  const submit = async () => {
    try {
      const savedBeforeSubmit=await flush();
      if(!savedBeforeSubmit)return;
      await api.post(`/submissions/${id}/submit`); editingSubmittedRef.current=false; setMode('done');
    }
    catch (e) {
      if (e.response?.status === 409) { setUpdateNoticeVisible(true); sessionStorage.setItem(updateKey, 'true'); toast(msg(e)); await load(); return; }
      const m = e.response?.data?.missing;
      if (m?.length) { setCur(Math.max(0, Q.findIndex((x) => x.id === m[0].questionId))); setMode('ask'); setErr('Required answers are missing.'); } else toast(msg(e));
    }
  };

  if (mode === 'review') {
    const miss = Q.filter((q) => q.mandatory && !has(ans[q.id])).length;
    return (
      <>{top}<div className="page respondent-page">{updateNotice}{progress}
        <div className="resp-layout resp-layout--review" style={{'--resp-index-width':`${indexWidth}px`}}><div className="resp-section-pane">{index}</div>
          <div className="resp-splitter" role="separator" aria-orientation="vertical" aria-label="Resize section list" aria-valuenow={indexWidth} tabIndex={0} onPointerDown={beginIndexResize} onDoubleClick={()=>setIndexWidth(DEFAULT_INDEX_WIDTH)} onKeyDown={e=>{if(e.key==='ArrowLeft')setIndexWidth(x=>Math.max(240,x-20));if(e.key==='ArrowRight')setIndexWidth(x=>Math.min(520,x+20));if(e.key==='Home')setIndexWidth(DEFAULT_INDEX_WIDTH);}}><span/></div>
          <div className="resp-question-pane resp-question-pane--review">
            <span className="section-index-label review-index-label">Review</span><p className="question-text">Ready to submit?</p>
            {secState.map(({ s, qs, k }) => <div className="review-summary-row" key={s.id}>
              <span className="review-summary-row__name">{s.name}</span>
              <div className="review-summary-track" role="img" aria-label={`${k} of ${qs.length} answered`}>
                <i style={{ left: `${qs.length ? (k / qs.length) * 100 : 0}%` }} />
              </div>
              <b className="review-summary-row__count mono">{k}/{qs.length}</b>
            </div>)}
            <div className="error-text review-error">{miss ? `${miss} required questions are unanswered.` : ''}</div>
            <div className="nav-row"><button className="link-btn" onClick={() => { setMode('ask'); setCur(Q.length - 1); }}>← Back</button><button className="btn-solid" onClick={submit}>Submit response</button></div>
          </div>
        </div>
      </div></>
    );
  }

  const secQs = Q.filter((x) => x.sec.id === current.sec.id);
  return (
     <>{top}<div className="page respondent-page">{updateNotice}{progress}
      <div className="resp-layout" style={{'--resp-index-width':`${indexWidth}px`}}><div className="resp-section-pane">{index}</div>
        <div className="resp-splitter" role="separator" aria-orientation="vertical" aria-label="Resize section list" aria-valuenow={indexWidth} tabIndex={0} onPointerDown={beginIndexResize} onDoubleClick={()=>setIndexWidth(DEFAULT_INDEX_WIDTH)} onKeyDown={e=>{if(e.key==='ArrowLeft')setIndexWidth(x=>Math.max(240,x-20));if(e.key==='ArrowRight')setIndexWidth(x=>Math.min(520,x+20));if(e.key==='Home')setIndexWidth(DEFAULT_INDEX_WIDTH);}}><span/></div>
        <div className="resp-question-pane">
          {d.readOnly && <p className="error-text">This form is closed. Your answers are read-only.</p>}
          <div className="toggle-row">
            <span className="section-progress-label">{current.sec.name} <i/> {secQs.filter((x) => !has(ans[x.id])).length} left</span>
            <div className="show-all-control"><span>Show all questions</span><Switch on={all} onClick={() => !d.readOnly&&setAll(!all)} /></div>
          </div>
          <div className="resp-question-scroll" ref={questionScroll} key={current.sec.id}>
            {all ? secQs.map((q) => block(q, true)) : block(current)}
            <div className="error-text">{err}</div>
            <div className="nav-row">
              <button className="link-btn" disabled={d.readOnly} onClick={back}>← Back</button>
              <button className="btn-solid" disabled={d.readOnly} onClick={next}>{all ? 'Next section →' : cur === Q.length - 1 ? 'Review →' : 'Next →'}</button>
            </div>
          </div>
        </div>
      </div>
    </div></>
  );
}
