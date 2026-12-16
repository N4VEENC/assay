import { useEffect, useRef, useState } from 'react';
import { Link, useLocation, useNavigate, useParams } from 'react-router-dom';
import { api, msg } from '../api';
import { AdminBar, DD, FormBar, getLayoutScale, Switch, toast } from '../components.jsx';
import TableScroll from '../components/TableScroll.jsx';

const types = [
  ['SHORT','Short answer','▱'],['LONG','Paragraph','☷'],['SINGLE','Multiple choice','◉'],['MULTI','Checkboxes','☑'],['DROPDOWN','Dropdown','▾'],['YES_NO','Yes / No','⇄'],['SCALE','Linear scale','╱'],['RATING','Rating','☆'],['LIKERT','Likert','▤'],['NPS','Net promoter','⌁'],['RANKING','Ranking','⇅'],['DATE','Date','▦'],['TIME','Time','◷'],['NUMBER','Number','#'],['EMAIL','Email','@']
].map(([value,label,icon])=>({value,label,icon}));
const validations = [{value:'none',label:'No validation'},{value:'minLength',label:'Minimum length'},{value:'maxLength',label:'Maximum length'},{value:'number',label:'Number range'},{value:'email',label:'Email format'},{value:'requireComment',label:'Evidence required'},{value:'date',label:'Date range'}];
const choices = ['SINGLE','MULTI','DROPDOWN','YES_NO','LIKERT','RANKING'];
const has = (value,key) => Object.prototype.hasOwnProperty.call(value,key);
const toValidation = (v) => !v ? 'none' : v.requireComment ? 'requireComment' : has(v,'minLength') ? 'minLength' : has(v,'maxLength') ? 'maxLength' : has(v,'min') || has(v,'max') ? 'number' : v.emailFormat ? 'email' : has(v,'minDate') || has(v,'maxDate') ? 'date' : 'none';
const validationsFor = (type) => validations.filter(({value}) => value==='none'||value==='requireComment'||(['SHORT','LONG','EMAIL'].includes(type)&&['minLength','maxLength'].includes(value))||(type==='NUMBER'&&value==='number')||(type==='EMAIL'&&value==='email')||(type==='DATE'&&value==='date'));
const validationValue = (kind) => kind==='none'?null:kind==='requireComment'?{requireComment:true}:kind==='email'?{emailFormat:true}:kind==='minLength'?{minLength:0}:kind==='maxLength'?{maxLength:500}:kind==='number'?{min:0,max:100}:{minDate:null,maxDate:null};
const splitDateTime12 = (value) => {
  if (!value) return { date: '', time: '09:00', hour: '09', minute: '00', period: 'AM' };
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) return { date: '', time: '09:00', hour: '09', minute: '00', period: 'AM' };
  const pad = (number) => String(number).padStart(2,'0');
  const hour = date.getHours();
  return {
    date: `${date.getFullYear()}-${pad(date.getMonth()+1)}-${pad(date.getDate())}`,
    time: `${pad(hour % 12 || 12)}:${pad(date.getMinutes())}`,
    hour: pad(hour % 12 || 12),
    minute: pad(date.getMinutes()),
    period: hour >= 12 ? 'PM' : 'AM',
  };
};
const joinDateTime12 = (dateValue, hourValue, minuteValue, period) => {
  if (!dateValue) return null;
  const dateMatch = dateValue.match(/^(\d{4})-(\d{2})-(\d{2})$/);
  if (!dateMatch) return null;
  let hour = Number(hourValue);
  const minute = Number(minuteValue);
  if (hour < 1 || hour > 12 || minute < 0 || minute > 59) return null;
  if (period === 'PM' && hour !== 12) hour += 12;
  if (period === 'AM' && hour === 12) hour = 0;
  const date = new Date(Number(dateMatch[1]), Number(dateMatch[2])-1, Number(dateMatch[3]), hour, minute);
  if (Number.isNaN(date.getTime())) return null;
  return date.toISOString();
};

export default function Builder() {
  const { id } = useParams();
  const location = useLocation();
  const navigate = useNavigate();
  const [d,setD] = useState(null), [section,setSection] = useState(null), [question,setQuestion] = useState(null), [sideWidth,setSideWidth] = useState(400);
  const [drawer,setDrawer]=useState(false),[exp,setExp]=useState(''),[link,setLink]=useState(''),[drag,setDrag]=useState(null);
  const [openDate,setOpenDate]=useState(''),[openTime,setOpenTime]=useState('09:00'),[openPeriod,setOpenPeriod] = useState('AM');
  const [expDate,setExpDate]=useState(''),[expTime,setExpTime]=useState('09:00'),[expPeriod,setExpPeriod] = useState('AM');
  const [savingQuestion, setSavingQuestion] = useState(false);
  const [savingDraft, setSavingDraft] = useState(false);
  const [assignmentCount, setAssignmentCount] = useState(0);
  const savedTitle = useRef('');
  const load=async()=>{try{const [r,assignments]=await Promise.all([api.get(`/forms/${id}/builder`),api.get(`/forms/${id}/assignments`)]);savedTitle.current=r.data.form.title;setAssignmentCount(assignments.data.length);const opensAt=r.data.version?.opensAt||r.data.form?.opensAt||'';const expiresAt=r.data.version?.expiresAt||r.data.form?.expiresAt||'';const opening=splitDateTime12(opensAt),expiry=splitDateTime12(expiresAt);setOpenDate(opening.date);setOpenTime(opening.time);setOpenPeriod(opening.period);setExpDate(expiry.date);setExpTime(expiry.time);setExpPeriod(expiry.period);setD({...r.data,opensAt:opensAt?new Date(opensAt).toISOString():''});setExp(expiresAt?new Date(expiresAt).toISOString():'');setLink(r.data.form.link||'');setSection((s)=>r.data.sections.some(x=>x.id===s)?s:r.data.sections[0]?.id??null);}catch(e){toast(msg(e));}};
  useEffect(()=>{load();},[id]);
  useEffect(()=>{if(location.state?.openPublish)setDrawer(true);},[location.state]);
  const selected=d?.sections.find(s=>s.id===section);
  const mutate = async (request, successMessage) => {
    try {
      await request();
      if (successMessage) toast(successMessage);
      await load();
    } catch (error) {
      toast(msg(error));
    }
  };

  const saveTitle = async () => {
    const { title, description } = d.form;
    if (title === savedTitle.current) return;
    try {
      await api.put(`/forms/${id}`, { title, description: description || '' });
      savedTitle.current = title;
      toast('Form title saved');
    } catch (error) {
      toast(msg(error));
    }
  };
  const updateLocal=(qid,patch)=>setD((old)=>({...old,sections:old.sections.map(s=>({...s,questions:s.questions.map(q=>q.id===qid?{...q,...patch}:q)}))}));
  const saveQ = async (q) => {
    const validation = q.validation;
    const kind = toValidation(validation);
    if (kind === 'date') {
      const { minDate, maxDate } = validation;
      if (!minDate && !maxDate) return toast('Set an earliest date, a latest date, or both.');
      if (minDate && maxDate && minDate > maxDate) return toast('Earliest date must be on or before latest date.');
    }
    if (kind === 'number') {
      const { min, max } = validation;
      if (min == null && max == null) return toast('Set a minimum, a maximum, or both.');
      if (min != null && max != null && Number(min) > Number(max)) return toast('Minimum must be less than or equal to maximum.');
    }
    if (kind === 'minLength' || kind === 'maxLength') {
      const value = validation[kind];
      if (value == null || !Number.isInteger(Number(value)) || Number(value) < 0) return toast('Enter a whole number of 0 or more.');
    }
    setSavingQuestion(true);
    try {
      const { data } = await api.put(`/questions/${q.id}`, {
        dimensionId: q.dimensionId, text: q.text, type: q.type, helpText: q.helpText,
        mandatory: q.mandatory, validation, config: q.config,
        options: q.options.map(({ id, label, score, isNa }) => ({ id, label, score, isNa })),
      });
      setD(current => ({ ...current, sections: current.sections.map(section => ({
        ...section,
        questions: section.questions.map(item => item === q ? { ...item, ...data } : item),
      })) }));
      toast('Question saved');
    } catch (error) {
      toast(msg(error));
    } finally {
      setSavingQuestion(false);
    }
  };
  const addSection=()=>mutate(async()=>{const r=await api.post(`/forms/${id}/sections`,{name:'New section',code:''});setSection(r.data.id);});
  const addDim=()=>selected&&mutate(()=>api.post(`/sections/${selected.id}/dimensions`,{name:'New dimension'}));
  const addQuestion=()=>selected&&mutate(async()=>{const r=await api.post(`/sections/${selected.id}/questions`,{dimensionId:selected.dimensions[0]?.id??null,text:'New question',type:'SHORT',helpText:'',mandatory:false,validation:null,config:null,options:[]});setQuestion(r.data.id);});
  const beginResize=(e)=>{e.preventDefault();const start=e.clientX,width=sideWidth,scale=getLayoutScale();document.body.classList.add('is-resizing');const move=(event)=>setSideWidth(Math.min(520,Math.max(240,width+(event.clientX-start)/scale)));const end=()=>{document.removeEventListener('pointermove',move);document.removeEventListener('pointerup',end);document.body.classList.remove('is-resizing');};document.addEventListener('pointermove',move);document.addEventListener('pointerup',end,{once:true});};
  const saveDraft = async () => {
    setSavingDraft(true);
    try {
      await mutate(() => api.post(`/forms/${id}/save-draft`), 'Draft saved');
    } finally {
      setSavingDraft(false);
    }
  };
  const publish=async()=>{const opensAt=openDate?joinDateTime12(openDate,openTime.split(':')[0],openTime.split(':')[1],openPeriod):null,expiresAt=expDate?joinDateTime12(expDate,expTime.split(':')[0],expTime.split(':')[1],expPeriod):null;if(openDate&&!opensAt)return toast('Enter a valid opening time in 12-hour format');if(expDate&&!expiresAt)return toast('Enter a valid expiry time in 12-hour format');try{const r=await api.post(`/forms/${id}/publish`,{opensAt,expiresAt});setLink(r.data.link);toast('Published');await load();}catch(e){toast(msg(e));}};
  const unpublish=async()=>{try{await api.post(`/forms/${id}/unpublish`);setD((old)=>old?{...old,form:{...old.form,storedStatus:'CLOSED',displayStatus:'CLOSED'}}:old);toast('Form unpublished. The share link is now closed.');await load();}catch(e){toast(msg(e));}};
  const reorder=async(type,parentId,items,from,to)=>{const group=`${type}-${parentId??'all'}`,before=new Map([...document.querySelectorAll(`[data-flip-group="${group}"] [data-flip-item]`)].map(el=>[el.dataset.flipItem,el.getBoundingClientRect().top]));const next=[...items];const [x]=next.splice(from,1);next.splice(to,0,x);setD((old)=>({...old,sections:type==='SECTIONS'?next:old.sections.map(s=>s.id===parentId?{...s,[type==='DIMENSIONS'?'dimensions':'questions']:next}:s)}));requestAnimationFrame(()=>{for(const el of document.querySelectorAll(`[data-flip-group="${group}"] [data-flip-item]`)){const delta=(before.get(el.dataset.flipItem)||el.getBoundingClientRect().top)-el.getBoundingClientRect().top;if(delta){el.style.transition='transform 0s';el.style.transform=`translateY(${delta/getLayoutScale()}px)`;requestAnimationFrame(()=>{el.style.transition='transform 280ms var(--ease)';el.style.transform='';});}}});try{await api.put(`/forms/${id}/order`,{type,parentId,ids:next.map(x=>x.id)});await load();}catch(e){toast(msg(e));await load();}};
  const copy = async () => {
    try {
      await navigator.clipboard.writeText(link);
      toast('Link copied');
    } catch {
      toast('Could not copy link');
    }
  };
  if(!d)return <><AdminBar id={id} active="builder"/><div className="page muted">Loading</div></>;
  if (d.form.displayStatus === 'ARCHIVED') return <>
    <AdminBar id={id} active="builder" />
    <FormBar id={id} active="builder" title={d.form.title} version={d.version.versionNo} status={d.form.displayStatus} />
    <main className="page">
      <div className="toolbar"><span className="spacer"/><Link className="link-btn" to={`/admin/forms/${id}/responses`}>View responses</Link></div>
      {d.form.description && <p className="muted">{d.form.description}</p>}
      {d.sections.length === 0 && <p className="muted">No sections.</p>}
      {d.sections.map(section => <section key={section.id}>
        <h2 className="h3">{section.code && `${section.code} · `}{section.name}</h2>
        <TableScroll label={`Questions in ${section.name}`}>
        <table className="table"><thead><tr><th>Question</th><th>Dimension</th><th>Type</th></tr></thead><tbody>
          {section.questions.map(item => <tr key={item.id}>
            <td className="table-prose">{item.text}{item.helpText && <div className="muted">{item.helpText}</div>}
              {item.options.length > 0 && <div className="muted">{item.options.map(option => option.label).join(' · ')}</div>}
            </td>
            <td>{section.dimensions.find(dimension => dimension.id === item.dimensionId)?.name}</td>
            <td>{types.find(type => type.value === item.type)?.label || item.type}{item.mandatory ? ' · Required' : ''}</td>
          </tr>)}
        </tbody></table>
        </TableScroll>
      </section>)}
    </main>
  </>;
  return <>
    <AdminBar id={id} active="builder"/>
    <FormBar id={id} active="builder" title={d.form.title} version={d.version.versionNo} status={d.form.displayStatus}
      onTitleChange={(title)=>setD({...d,form:{...d.form,title}})} onTitleBlur={saveTitle}
      actions={<><span className="eyebrow form-context-meta">Step 1 of 3</span><button className="link-btn" disabled={savingDraft} onClick={saveDraft}>{savingDraft ? 'Saving…' : 'Save draft'}</button>{['DRAFT','SAVED'].includes(d.form.storedStatus) ? <button className="btn-solid" onClick={()=>navigate(`/admin/forms/${id}/audience`)}>Continue to respondents →</button> : <button className="btn-solid" onClick={()=>setDrawer(true)}>Publish</button>}</>} />
    <div className="builder" style={{'--builder-side-width':`${sideWidth}px`}}>
      <aside className="builder__side"><div className="side-head"><span className="eyebrow">Sections</span></div><div data-flip-group="SECTIONS-all">
        {d.sections.map((s,i)=><div key={s.id} data-flip-item={s.id} onDragOver={e=>e.preventDefault()} onDrop={e=>{e.preventDefault();if(drag?.type==='SECTIONS')reorder('SECTIONS',null,d.sections,drag.index,i);setDrag(null);}} className={'side-item'+(s.id===section?' is-active':'')}>
          <span className="handle" draggable onDragStart={e=>{e.stopPropagation();setDrag({type:'SECTIONS',id:s.id,index:i});e.dataTransfer.effectAllowed='move';}}>::</span><button className="side-item__select" onClick={()=>{setSection(s.id);setQuestion(null);}}>{s.code?s.code+' · ':''}{s.name}</button><span className="mono">{s.questions.length}</span>
        </div>)}
        </div>
        <button className="link-btn add-section" onClick={addSection}>+ Add section</button>
      </aside>
      <div className="builder-splitter" role="separator" aria-orientation="vertical" aria-label="Resize section list" aria-valuenow={sideWidth} tabIndex={0} onPointerDown={beginResize} onDoubleClick={()=>setSideWidth(400)} onKeyDown={e=>{if(e.key==='ArrowLeft')setSideWidth(x=>Math.max(240,x-20));if(e.key==='ArrowRight')setSideWidth(x=>Math.min(520,x+20));if(e.key==='Home')setSideWidth(400);}}><span/></div>
      <main className="builder__main">{!selected?<p className="muted">Add a section to start.</p>:<>
        <div className="builder-section-head"><div><span className="eyebrow">Section</span><input className="builder-section-name" defaultValue={selected.name} onBlur={e=>e.target.value!==selected.name&&mutate(()=>api.put(`/sections/${selected.id}`,{name:e.target.value,code:selected.code}), 'Section name saved')}/></div><button className="link-btn link-btn--danger" onClick={()=>confirm('Delete this section and its questions?')&&mutate(()=>api.delete(`/sections/${selected.id}`))}>Delete section</button></div>
        <div className="dimension-toolbar"><span className="eyebrow">Questions by dimension</span><button className="link-btn" onClick={addDim}>+ Add dimension</button></div>
        <div data-flip-group={`QUESTIONS-${selected.id}`}>{selected.dimensions.map((dim)=>({dim,questions:selected.questions.filter(q=>q.dimensionId===dim.id)})).map(({dim,questions:groupQuestions})=><section className="dimension-group" key={dim.id}>
          <div className="dimension-group__head"><input className="dimension-group__name" aria-label="Dimension name" defaultValue={dim.name} onBlur={e=>e.target.value!==dim.name&&mutate(()=>api.put(`/dimensions/${dim.id}`,{name:e.target.value}), 'Dimension name saved')}/><span className="eyebrow">{groupQuestions.length} {groupQuestions.length===1?'question':'questions'}</span><button className="link-btn link-btn--danger dimension-delete" onClick={()=>confirm('Delete this dimension and its questions?')&&mutate(()=>api.delete(`/dimensions/${dim.id}`))}>Delete dimension</button></div>
          {groupQuestions.map((q)=>{const i=selected.questions.findIndex(x=>x.id===q.id);return <div key={q.id} data-flip-item={q.id} onDragOver={e=>e.preventDefault()} onDrop={e=>{e.preventDefault();if(drag?.type==='QUESTIONS')reorder('QUESTIONS',selected.id,selected.questions,drag.index,i);setDrag(null);}}>
          <div className={'q-item__row'+(question===q.id?' is-open':'')}><span className="handle" draggable onDragStart={e=>{e.stopPropagation();setDrag({type:'QUESTIONS',id:q.id,index:i});e.dataTransfer.effectAllowed='move';}}>::</span><code className="q-item__id">{q.externalId||q.id}</code><button className="q-row-open" onClick={()=>setQuestion(question===q.id?null:q.id)}>{q.text}<br/><span className="muted">{selected.dimensions.find(x=>x.id===q.dimensionId)?.name}</span></button><span className="q-item__meta">{q.type.toLowerCase()}{q.mandatory&&<b> · req</b>}</span><span/></div>
          {question===q.id&&<div className="q-editor"><label className="field-label">Question</label><textarea rows="3" value={q.text} onChange={e=>updateLocal(q.id,{text:e.target.value})}/>
            <div className="field-grid"><label><span className="field-label">Type</span><DD label value={q.type} items={types} onChange={type=>{const keep=validationsFor(type).some(v=>v.value===toValidation(q.validation));updateLocal(q.id,{type,validation:keep?q.validation:null,config:type==='SCALE'?(q.type==='SCALE'?q.config:{min:1,max:5,labels:{},specialOptions:[]}):q.config,options:type==='YES_NO'?[{label:'Yes',isNa:false},{label:'No',isNa:false}]:type==='LIKERT'?['Strongly disagree','Disagree','Neutral','Agree','Strongly agree'].map(label=>({label,isNa:false})):choices.includes(type)?q.options:[]})}}/></label><label><span className="field-label">Dimension</span><DD value={String(q.dimensionId)} items={selected.dimensions.map(x=>({value:String(x.id),label:x.name}))} onChange={v=>updateLocal(q.id,{dimensionId:Number(v)})}/></label></div>
            <span className="field-label">Validation</span><DD value={toValidation(q.validation)} items={validationsFor(q.type)} onChange={v=>updateLocal(q.id,{validation:validationValue(v)})}/>
            {toValidation(q.validation)==='minLength'&&<label className="validation-single-value"><span className="field-label">Minimum characters</span><input type="number" min="0" step="1" value={q.validation.minLength??''} onChange={e=>updateLocal(q.id,{validation:{...q.validation,minLength:e.target.value===''?null:Number(e.target.value)}})}/></label>}
            {toValidation(q.validation)==='maxLength'&&<label className="validation-single-value"><span className="field-label">Maximum characters</span><input type="number" min="0" step="1" value={q.validation.maxLength??''} onChange={e=>updateLocal(q.id,{validation:{...q.validation,maxLength:e.target.value===''?null:Number(e.target.value)}})}/></label>}
            {toValidation(q.validation)==='number'&&<div className="field-grid validation-value-grid"><label><span className="field-label">Minimum value</span><input type="number" step="any" value={q.validation.min??''} onChange={e=>updateLocal(q.id,{validation:{...q.validation,min:e.target.value===''?null:Number(e.target.value)}})}/></label><label><span className="field-label">Maximum value</span><input type="number" step="any" value={q.validation.max??''} onChange={e=>updateLocal(q.id,{validation:{...q.validation,max:e.target.value===''?null:Number(e.target.value)}})}/></label><small className="muted">Set at least one bound.</small></div>}
            {toValidation(q.validation)==='date'&&<div className="field-grid validation-value-grid"><label><span className="field-label">Earliest date</span><input type="date" value={q.validation?.minDate||''} onChange={e=>updateLocal(q.id,{validation:{...q.validation,minDate:e.target.value||null}})}/></label><label><span className="field-label">Latest date</span><input type="date" value={q.validation?.maxDate||''} onChange={e=>updateLocal(q.id,{validation:{...q.validation,maxDate:e.target.value||null}})}/></label><small className="muted">Set at least one bound. Respondents must choose a date within the range.</small></div>}
            {choices.includes(q.type)&&<div className="options-editor"><span className="field-label">Options</span>{q.options.map((o,j)=><div className="option-row" key={o.id||j}><span>{j+1}</span><input value={o.label} onChange={e=>updateLocal(q.id,{options:q.options.map((x,k)=>k===j?{...x,label:e.target.value}:x)})}/><button className="link-btn link-btn--danger" onClick={()=>updateLocal(q.id,{options:q.options.filter((_,k)=>j!==k)})}>×</button></div>)}{!['YES_NO','LIKERT'].includes(q.type)&&<button className="link-btn" onClick={()=>updateLocal(q.id,{options:[...q.options,{label:'',score:null,isNa:false}]})}>+ Add option</button>}</div>}
            {q.type==='SCALE'&&<div className="options-editor scale-config-editor"><span className="field-label">Scale range and labels</span><div className="field-grid"><label><span className="field-label">Minimum value</span><input type="number" step="1" value={q.config?.min??1} onChange={e=>updateLocal(q.id,{config:{...q.config,min:e.target.value===''?null:Number(e.target.value)}})}/></label><label><span className="field-label">Maximum value</span><input type="number" step="1" value={q.config?.max??5} onChange={e=>updateLocal(q.id,{config:{...q.config,max:e.target.value===''?null:Number(e.target.value)}})}/></label></div>{Array.from({length:Math.max(0,Number(q.config?.max??5)-Number(q.config?.min??1)+1)},(_,index)=>Number(q.config?.min??1)+index).map(value=><label className="scale-label-editor" key={value}><span className="mono">{value}</span><input aria-label={`Label for scale value ${value}`} placeholder="Optional label" value={q.config?.labels?.[String(value)]||''} onChange={e=>updateLocal(q.id,{config:{...q.config,labels:{...q.config?.labels,[String(value)]:e.target.value}}})}/></label>)}</div>}
            <label className="field-label">Evidence hint</label><input value={q.helpText||''} onChange={e=>updateLocal(q.id,{helpText:e.target.value})}/><div className="mandatory-control"><span><b>Mandatory question</b><small>Respondents must answer before submitting.</small></span><Switch on={q.mandatory} onClick={()=>updateLocal(q.id,{mandatory:!q.mandatory})}/></div>
            <div className="question-editor-footer"><button className="btn-solid" disabled={savingQuestion} onClick={()=>saveQ(q)}>{savingQuestion ? 'Saving?' : 'Save question'}</button><div className="question-editor-footer__actions"><button className="link-btn" onClick={()=>mutate(()=>api.post(`/questions/${q.id}/clone`))}>Clone</button><button className="link-btn link-btn--danger" onClick={()=>confirm('Delete this question?')&&mutate(()=>api.delete(`/questions/${q.id}`))}>Delete</button><button className="link-btn" onClick={()=>setQuestion(null)}>Close</button></div></div>
          </div>}
        </div>})}
        </section>)}</div><button className="link-btn add-question" onClick={addQuestion}>+ Add question</button>
      </>}</main>
    </div>
    {drawer&&<div className="overlay"><div className="drawer" role="dialog" aria-modal="true" aria-labelledby="publish-title">
      <div className="drawer-heading"><span className="eyebrow">Publish</span><button className="link-btn" onClick={()=>setDrawer(false)}>Close</button></div>
      <h2 id="publish-title" className="h2">Share this assessment</h2>
      <div className="drawer-dates">
        <div className="publish-date-time-field"><span className="field-label">Opens at (optional)</span><div className="publish-date-time-row"><input type="date" value={openDate} onChange={e=>{const date=e.target.value;setOpenDate(date);setD(old=>({...old,opensAt:joinDateTime12(date,openTime.split(':')[0],openTime.split(':')[1],openPeriod)||''}))}}/><div className="publish-time-row">
          <DD value={openTime.split(':')[0]} items={hourItems} onChange={v=>{const time=`${v}:${openTime.split(':')[1]}`;setOpenTime(time);setD(old=>({...old,opensAt:joinDateTime12(openDate,v,openTime.split(':')[1],openPeriod)||''}))}}/>
          <DD value={openTime.split(':')[1]} items={minuteItems} onChange={v=>{const time=`${openTime.split(':')[0]}:${v}`;setOpenTime(time);setD(old=>({...old,opensAt:joinDateTime12(openDate,openTime.split(':')[0],v,openPeriod)||''}))}}/>
          <DD value={openPeriod} items={periodItems} onChange={period=>{setOpenPeriod(period);setD(old=>({...old,opensAt:joinDateTime12(openDate,openTime.split(':')[0],openTime.split(':')[1],period)||''}))}}/>
        </div></div></div>
        <div className="publish-date-time-field"><span className="field-label">Expires</span><div className="publish-date-time-row"><input type="date" value={expDate} onChange={e=>{const date=e.target.value;setExpDate(date);setExp(joinDateTime12(date,expTime.split(':')[0],expTime.split(':')[1],expPeriod)||'')}}/><div className="publish-time-row">
          <DD value={expTime.split(':')[0]} items={hourItems} onChange={v=>{const time=`${v}:${expTime.split(':')[1]}`;setExpTime(time);setExp(joinDateTime12(expDate,v,expTime.split(':')[1],expPeriod)||'')}}/>
          <DD value={expTime.split(':')[1]} items={minuteItems} onChange={v=>{const time=`${expTime.split(':')[0]}:${v}`;setExpTime(time);setExp(joinDateTime12(expDate,expTime.split(':')[0],v,expPeriod)||'')}}/>
          <DD value={expPeriod} items={periodItems} onChange={period=>{setExpPeriod(period);setExp(joinDateTime12(expDate,expTime.split(':')[0],expTime.split(':')[1],period)||'')}}/>
        </div></div></div>
      </div>
      <section className="drawer-audience-link"><span className="field-label">Audience</span><p>{assignmentCount === 0 ? 'Anyone with the link' : `${assignmentCount} specific ${assignmentCount === 1 ? 'respondent' : 'respondents'}`}</p><Link className="link-btn" to={`/admin/forms/${id}/audience`}>Change respondents</Link></section>
      {link&&<section className="drawer-link-section"><label className="field-label" htmlFor="published-form-link">Link</label><div className="drawer-link-row"><input id="published-form-link" className="drawer-link-input" readOnly value={link}/><button className="link-btn" onClick={copy}>Copy</button></div>{d.form.displayStatus==='CLOSED'&&<p className="drawer-closed-status" role="status"><span className="status-dot status-dot--bad" aria-hidden="true"/>Form unpublished. This link is closed.</p>}</section>}
      <div className="drawer-actions"><button className="btn-solid" onClick={publish}>{d.form.displayStatus==='CLOSED'?'Publish to reopen':link?'Publish again':'Publish form'}</button><div className="row drawer-secondary-actions"><Link className="link-btn" to={`/admin/forms/${id}/audience`}>Back to respondents</Link>{link&&d.form.displayStatus!=='CLOSED'&&<><button className="link-btn" onClick={()=>mutate(async()=>{const r=await api.post(`/forms/${id}/link/regenerate`);setLink(r.data.link);}, 'New link generated')}>Regenerate</button><button className="link-btn link-btn--danger" onClick={unpublish}>Unpublish</button></>}{link&&<a className="link-btn" href={link} target="_blank" rel="noreferrer">Open link</a>}</div></div>
    </div></div>}
  </>;
}

const hourItems = Array.from({length:12},(_,i)=>{const value=String(i+1).padStart(2,'0');return {value,label:value};});
const minuteItems = Array.from({length:60},(_,i)=>{const value=String(i).padStart(2,'0');return {value,label:value};});
const periodItems=[{value:'AM',label:'AM'},{value:'PM',label:'PM'}];
