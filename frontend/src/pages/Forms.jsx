import { useEffect, useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { api, msg } from '../api';
import { AdminBar, fmt, toast } from '../components.jsx';

const DOT = { OPEN: 'ok', PUBLISHED: 'info', DRAFT: '', SAVED: 'warn', EXPIRED: 'bad', CLOSED: 'bad' };

export default function Forms() {
  const nav = useNavigate();
  const [rows, setRows] = useState(null);
  const [drawer, setDrawer] = useState(false);
  const [title, setTitle] = useState('');
  const [file, setFile] = useState(null);
  const [errs, setErrs] = useState([]);
  const load = () => api.get('/forms/overview').then((r) => setRows(r.data)).catch((e) => toast(msg(e)));
  useEffect(() => { load(); }, []);

  const create = async () => {
    setErrs([]);
    if (!title.trim()) { setErrs([{ message: 'Title is required' }]); return; }
    try {
      let id;
      if (file) {
        const fd = new FormData(); fd.append('title', title); fd.append('file', file);
        id = (await api.post('/forms/import', fd)).data.id;
      } else id = (await api.post('/forms', { title })).data.id;
      nav(`/admin/forms/${id}/builder`);
    } catch (e) { setErrs(e.response?.data?.importErrors || [{ message: msg(e) }]); }
  };

  return (
    <>
      <AdminBar active="forms" />
      <div className="page">
        <div className="toolbar toolbar--end"><button className="btn-solid btn-solid--xl" onClick={() => setDrawer(true)}>+ New form</button></div>
        <div className="table-wrap">
          <table className="table forms-table">
            <thead><tr>
              <th>Form</th><th>Status</th><th>Questions</th>
              <th>Respondents</th>
              <th>Last activity</th><th>Expires</th>
            </tr></thead>
            <tbody>
              {rows === null && <tr><td className="muted" colSpan="6">Loading</td></tr>}
              {rows?.length === 0 && <tr><td className="muted" colSpan="6">No forms yet.</td></tr>}
              {rows?.map((f) => {
                const assigned = f.assigned;
                const submitted = Number(f.submitted) || 0;
                const responded = Number(f.responded) || 0;
                const total = assigned ?? responded;
                const inProgress = Math.max(0, responded - submitted);
                const notStarted = assigned == null ? null : Math.max(0, assigned - responded);
                const destination = responded > 0 ? 'responses' : 'builder';
                return (
                  <tr key={f.id}>
                    <td><button className="form-name-link" onClick={() => nav(`/admin/forms/${f.id}/${destination}`)}>{f.title}</button><br /><span className="muted mono">v{f.versionNo}</span></td>
                    <td><i className={'status-dot' + (DOT[f.displayStatus] ? ' status-dot--' + DOT[f.displayStatus] : '')} />{f.displayStatus}{f.displayStatus === 'PUBLISHED' && f.opensAt && <span className="forms-cell-detail mono">Opens {fmt(f.opensAt)}</span>}</td>
                    <td className="num forms-question-count">{f.questionCount ?? 0}<span className="forms-cell-detail">{f.sectionCount ?? 0} sections</span></td>
                    <td className="forms-progress-cell">
                      <span className="forms-audience">{assigned == null ? 'Anyone with the link' : `${assigned} assigned`}</span>
                      {total > 0 ? <div className="forms-progress-summary" role="group" aria-label={`${submitted} submitted, ${inProgress} in progress${notStarted == null ? '' : `, ${notStarted} not started`}`}>
                        <span><b>{submitted}</b> submitted</span><i>·</i>
                        <span><b>{inProgress}</b> in progress</span>
                        {notStarted != null && <><i>·</i><span><b>{notStarted}</b> not started</span></>}
                      </div> : <span className="muted">No responses yet</span>}
                    </td>
                    <td className="num">{fmt(f.lastActivityAt)}</td>
                    <td className="num">{fmt(f.expiresAt)}</td>
                  </tr>
                );
              })}
            </tbody>
          </table>
        </div>
      </div>
      {drawer && (
        <div className="overlay"><div className="drawer">
          <span className="eyebrow">New form</span>
          <h2 className="h2">Create a form</h2>
          <label className="field-label">Title</label><input value={title} onChange={(e) => setTitle(e.target.value)} />
          <label className="field-label">CSV file (optional)</label><input type="file" accept=".csv" onChange={(e) => setFile(e.target.files[0] || null)} />
          <div className="import-errors">
            {errs.map((x, i) => <div key={i} className="error-text">{x.row ? `Row ${x.row}${x.column ? ' · ' + x.column : ''}: ` : ''}{x.message}</div>)}
          </div>
          <div className="row drawer-form-actions">
            <button className="btn-solid" onClick={create}>{file ? 'Import' : 'Start blank'}</button>
            <button className="link-btn link-btn--quiet" onClick={() => { setDrawer(false); setErrs([]); }}>Close</button>
          </div>
        </div></div>
      )}
    </>
  );
}
