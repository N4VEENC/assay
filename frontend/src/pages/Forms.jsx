import { useEffect, useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { api, msg } from '../api';
import { AdminBar, fmt, toast } from '../components.jsx';
import { RecordActions, RecordDialog } from '../components/AdminRecordActions.jsx';
import TableScroll from '../components/TableScroll.jsx';
import AdminListToolbar, { AdminListFilter } from '../components/AdminListToolbar.jsx';

const DOT = { OPEN: 'ok', PUBLISHED: 'info', DRAFT: '', SAVED: 'warn', EXPIRED: 'bad', CLOSED: 'bad' };
const STATUS = { OPEN: 'Published', PUBLISHED: 'Scheduled', DRAFT: 'Draft', SAVED: 'Draft', EXPIRED: 'Expired', CLOSED: 'Closed', ARCHIVED: 'Archived' };
const statusOptions = ['All statuses', 'Draft', 'Scheduled', 'Published', 'Expired', 'Closed'].map(label => ({ value: label, label }));
const audienceOptions = [
  { value: 'all', label: 'All respondents' }, { value: 'assigned', label: 'Assigned only' }, { value: 'public', label: 'Anyone with link' },
];
const recent = value => Date.parse(value) || 0;
const expiry = value => Date.parse(value) || Infinity;
const formSorts = [
  { value: 'created', label: 'Newest created', compare: (a, b) => recent(b.createdAt) - recent(a.createdAt) },
  { value: 'activity', label: 'Recent activity', compare: (a, b) => recent(b.lastActivityAt) - recent(a.lastActivityAt) },
  { value: 'expiry', label: 'Expiry soonest', compare: (a, b) => expiry(a.expiresAt) - expiry(b.expiresAt) },
  { value: 'title', label: 'Name A–Z', compare: (a, b) => a.title.localeCompare(b.title, undefined, { sensitivity: 'base', numeric: true }) },
  { value: 'submitted', label: 'Most submitted', compare: (a, b) => (b.submitted || 0) - (a.submitted || 0) },
];

export default function Forms() {
  const nav = useNavigate();
  const [rows, setRows] = useState(null);
  const [drawer, setDrawer] = useState(false);
  const [title, setTitle] = useState('');
  const [file, setFile] = useState(null);
  const [errs, setErrs] = useState([]);
  const [archived, setArchived] = useState(false);
  const [query, setQuery] = useState('');
  const [status, setStatus] = useState('All statuses');
  const [audience, setAudience] = useState('all');
  const [sort, setSort] = useState('created');
  const [selectedForm, setSelectedForm] = useState(null);
  const [changing, setChanging] = useState(false);
  const [changeError, setChangeError] = useState('');
  const [refresh, setRefresh] = useState(0);
  const [loadError, setLoadError] = useState('');
  useEffect(() => {
    const controller = new AbortController();
    api.get('/forms/overview', { params: { archived }, signal: controller.signal })
      .then(response => { if (!controller.signal.aborted) { setRows(response.data); setLoadError(''); } })
      .catch(error => { if (!controller.signal.aborted) { setRows(current => current ?? []); setLoadError(msg(error)); } });
    return () => controller.abort();
  }, [archived, refresh]);

  useEffect(() => {
    const refreshIfVisible = () => { if (!document.hidden) setRefresh(value => value + 1); };
    window.addEventListener('focus', refreshIfVisible);
    const timer = setInterval(refreshIfVisible, 15000);
    return () => { window.removeEventListener('focus', refreshIfVisible); clearInterval(timer); };
  }, []);

  const changeFilter = (value) => {
    if (archived === value) return;
    setRows(null);
    setLoadError('');
    setArchived(value);
  };

  const copyShareLink = async (link) => {
    try {
      await navigator.clipboard.writeText(link);
      toast('Share link copied');
    } catch {
      toast('Could not copy share link');
    }
  };

  const changeArchiveStatus = async () => {
    setChanging(true);
    setChangeError('');
    try {
      if (selectedForm.mode === 'delete') await api.delete(`/forms/${selectedForm.id}/permanent`);
      else if (archived) await api.post(`/forms/${selectedForm.id}/restore`);
      else await api.delete(`/forms/${selectedForm.id}`);
      setRows(current => current.filter(form => form.id !== selectedForm.id));
      setRefresh(value => value + 1);
      setSelectedForm(null);
      toast(selectedForm.mode === 'delete' ? 'Form permanently deleted' : archived ? 'Form restored as closed' : 'Form archived');
    } catch (error) {
      setChangeError(msg(error));
    } finally {
      setChanging(false);
    }
  };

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

  const term = query.trim().toLowerCase();
  const visibleRows = rows?.filter(form => form.title.toLowerCase().includes(term)
    && (archived || status === 'All statuses' || STATUS[form.displayStatus] === status)
    && (audience === 'all' || (audience === 'assigned' ? form.assigned != null : form.assigned == null)))
    .sort(formSorts.find(item => item.value === sort).compare);
  const filtering = term || (!archived && status !== 'All statuses') || audience !== 'all';

  return (
    <>
      <AdminBar active="forms" />
      <main className="page admin-list-page">
        <AdminListToolbar title="Forms" otherView="Archived" alternate={archived} onViewChange={changeFilter}
          searchLabel="Search forms" query={query} onSearch={setQuery}
          action={<button className="btn-solid" onClick={() => setDrawer(true)}>+ New form</button>}>
          {!archived && <AdminListFilter type="status" label="Status" defaultValue="All statuses" value={status} items={statusOptions} onChange={setStatus} />}
          <AdminListFilter type="audience" label="Respondents" defaultValue="all" value={audience} items={audienceOptions} onChange={setAudience} />
          <AdminListFilter type="sort" label="Sort" defaultValue="created" value={sort} items={formSorts} onChange={setSort} />
        </AdminListToolbar>
        {loadError && <p className="error-text" role="status">Could not refresh forms. {loadError}</p>}
        <TableScroll label="Forms table" pinFirst>
          <table className="table forms-table">
            <thead><tr>
              <th>Form</th><th>Status</th><th>Questions</th>
              <th>Respondents</th>
              <th>Last activity</th><th>Expires</th><th>Share link</th><th>Actions</th>
            </tr></thead>
            <tbody>
              {rows === null && <tr><td className="muted" colSpan="8">Loading</td></tr>}
              {visibleRows?.length === 0 && <tr><td className="muted" colSpan="8">{filtering ? 'No forms match these filters.' : archived ? 'No archived forms.' : 'No active forms.'}</td></tr>}
              {visibleRows?.map((f) => {
                const assigned = f.assigned;
                const submitted = Number(f.submitted) || 0;
                const responded = Number(f.responded) || 0;
                const total = assigned ?? responded;
                const inProgress = Math.max(0, responded - submitted);
                const notStarted = assigned == null ? null : Math.max(0, assigned - responded);
                const destination = !archived && responded > 0 ? 'responses' : 'builder';
                const actions = [
                  { label: 'View responses', run: () => nav(`/admin/forms/${f.id}/responses`) },
                  { label: archived ? 'View form' : 'Edit form', run: () => nav(`/admin/forms/${f.id}/builder`) },
                  { label: archived ? 'Restore form' : 'Archive form', danger: !archived, run: () => { setChangeError(''); setSelectedForm({ ...f, mode: archived ? 'restore' : 'archive' }); } },
                  ...(archived ? [{ label: 'Delete permanently', danger: true, run: () => { setChangeError(''); setSelectedForm({ ...f, mode: 'delete' }); } }] : []),
                ];
                return (
                  <tr key={f.id}>
                    <td>
                      <button className="form-name-link table-identity" title={f.title} onClick={() => nav(`/admin/forms/${f.id}/${destination}`)}>{f.title}</button>
                      <span className="muted mono">v{f.versionNo}</span>
                    </td>
                    <td><i className={'status-dot' + (DOT[f.displayStatus] ? ' status-dot--' + DOT[f.displayStatus] : '')} />{STATUS[f.displayStatus] ?? f.displayStatus}{f.displayStatus === 'PUBLISHED' && f.opensAt && <span className="forms-cell-detail mono">Opens {fmt(f.opensAt)}</span>}</td>
                    <td className="num forms-question-count">{f.questionCount ?? 0}<span className="forms-cell-detail">{f.sectionCount ?? 0} sections</span></td>
                    <td className="forms-progress-cell">
                      <span className="forms-audience">{assigned == null ? archived ? 'Link closed' : 'Anyone with the link' : `${assigned} assigned`}</span>
                      {total > 0 ? <div className="forms-progress-summary" role="group" aria-label={`${submitted} submitted, ${inProgress} in progress${notStarted == null ? '' : `, ${notStarted} not started`}`}>
                        <span><b>{submitted}</b> submitted</span><i>·</i>
                        <span><b>{inProgress}</b> in progress</span>
                        {notStarted != null && <><i>·</i><span><b>{notStarted}</b> not started</span></>}
                      </div> : <span className="muted">No responses yet</span>}
                    </td>
                    <td className="num">{fmt(f.lastActivityAt)}</td>
                    <td className="num">{fmt(f.expiresAt)}</td>
                    <td className="forms-share-link-cell">
                      {f.link ? <button type="button" className="link-btn" aria-label={`Copy link for ${f.title}`} onClick={() => copyShareLink(f.link)}>Copy link</button> : <span className="muted">—</span>}
                    </td>
                    <td><RecordActions label={f.title} actions={actions} /></td>
                  </tr>
                );
              })}
            </tbody>
          </table>
        </TableScroll>
      </main>
      {selectedForm && <RecordDialog
        title={selectedForm.mode === 'delete' ? 'Delete form permanently?' : archived ? 'Restore form?' : 'Archive form?'}
        confirmLabel={selectedForm.mode === 'delete' ? 'Delete permanently' : archived ? 'Restore form' : 'Archive form'}
        danger={selectedForm.mode === 'delete' || !archived}
        pending={changing} error={changeError} onConfirm={changeArchiveStatus} onClose={() => setSelectedForm(null)}>
        <p className="admin-record-dialog-subject"><strong>{selectedForm.title}</strong></p>
        <p className="muted">{selectedForm.mode === 'delete'
          ? 'This permanently removes the form, all versions, assignments, submissions, answers, and response history. This cannot be undone.'
          : archived
            ? 'The form returns to the active list as closed. Publish it when you’re ready to accept responses.'
            : 'The share link closes and respondents lose access. You can still view and export past responses from Archived.'}</p>
      </RecordDialog>}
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
