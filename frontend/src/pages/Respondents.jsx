import { useEffect, useState } from 'react';
import { Link, useLocation, useNavigate } from 'react-router-dom';
import { api, msg } from '../api';
import { AdminBar, fmt, toast } from '../components.jsx';
import { RecordActions, RecordDialog } from '../components/AdminRecordActions.jsx';
import TableScroll from '../components/TableScroll.jsx';
import AdminListToolbar, { AdminListFilter } from '../components/AdminListToolbar.jsx';

const sameExpiry = (row, credential) => credential
  && Date.parse(row.temporaryPasswordExpiresAt) === Date.parse(credential.temporaryPasswordExpiresAt);
const passwordExpired = row => Date.parse(row.temporaryPasswordExpiresAt) <= Date.now();
const accountStatus = row => !row.mustChangePassword ? 'Active' : passwordExpired(row) ? 'Temporary password expired' : 'Password change required';
const accountStatuses = ['All statuses', 'Active', 'Password change required', 'Temporary password expired']
  .map(label => ({ value: label, label }));
const dateOrder = value => Date.parse(value) || 0;
const respondentSorts = [
  { value: 'name', label: 'Name A–Z', compare: (a, b) => a.name.localeCompare(b.name, undefined, { sensitivity: 'base', numeric: true }) },
  { value: 'created', label: 'Newest created', compare: (a, b) => dateOrder(b.createdAt) - dateOrder(a.createdAt) },
  { value: 'oldest-created', label: 'Oldest created', compare: (a, b) => dateOrder(a.createdAt) - dateOrder(b.createdAt) },
  { value: 'login', label: 'Recent sign-in', compare: (a, b) => dateOrder(b.lastLoginAt) - dateOrder(a.lastLoginAt) },
];

export function Respondents() {
  const location = useLocation();
  const navigate = useNavigate();
  const importedRespondents = Array.isArray(location.state?.importedRespondents) ? location.state.importedRespondents : null;
  const importedIds = new Set((importedRespondents || []).map(row => row.id));
  const [rows, setRows] = useState(null);
  const [query, setQuery] = useState('');
  const [revealed, setRevealed] = useState({});
  const [revision, setRevision] = useState(0);
  const [generating, setGenerating] = useState(false);
  const [error, setError] = useState('');
  const [disabled, setDisabled] = useState(false);
  const [status, setStatus] = useState('All statuses');
  const [sort, setSort] = useState('name');
  const [dialog, setDialog] = useState(null);
  const [changing, setChanging] = useState(false);
  const [changeError, setChangeError] = useState('');
  const [exporting, setExporting] = useState(false);
  useEffect(() => {
    const refresh = () => { if (!document.hidden) setRevision(current => current + 1); };
    const timer = setInterval(refresh, 5000);
    window.addEventListener('focus', refresh);
    return () => { clearInterval(timer); window.removeEventListener('focus', refresh); };
  }, []);

  useEffect(() => {
    const controller = new AbortController();
    const timer = setTimeout(async () => {
      try {
        const { data } = await api.get('/admin/respondents', { params: { q: query, disabled }, signal: controller.signal });
        if (!controller.signal.aborted) {
          setRows(data);
          setRevealed(current => Object.fromEntries(data.filter(row => row.hasTemporaryPassword
            && sameExpiry(row, current[row.id])).map(row => [row.id, current[row.id]])));
          setError('');
        }
      } catch (cause) {
        if (!controller.signal.aborted) { setRows([]); setError(msg(cause)); }
      }
    }, 180);
    return () => { clearTimeout(timer); controller.abort(); };
  }, [query, disabled, revision]);

  const changeFilter = (value) => {
    if (value === disabled) return;
    setRows(null);
    setDisabled(value);
  };

  const changeStatus = async () => {
    const { row } = dialog;
    setChanging(true);
    setChangeError('');
    try {
      if (dialog.delete) await api.delete(`/admin/respondents/${row.id}/permanent`);
      else await api.put(`/admin/respondents/${row.id}/status`, { status: disabled ? 'ACTIVE' : 'DISABLED' });
      setRows(current => current.filter(item => item.id !== row.id));
      hidePassword(row.id);
      setRevision(current => current + 1);
      setDialog(null);
      toast(dialog.delete ? 'Respondent permanently deleted' : disabled ? 'Respondent re-enabled' : 'Respondent disabled');
    } catch (cause) {
      setChangeError(msg(cause));
    } finally {
      setChanging(false);
    }
  };

  const regenerate = async (respondent) => {
    const action = respondent.mustChangePassword ? 'Generate a new temporary password' : 'Reset the password';
    if (!confirm(`${action} for ${respondent.name} (${respondent.email})? Their current password will stop working, and they will need to choose a new one after signing in with the temporary password.`)) return;
    setGenerating(true);
    try {
      const { data } = await api.post(`/admin/respondents/${respondent.id}/temporary-password`);
      hidePassword(respondent.id);
      setRows(current => current?.map(row => row.id === respondent.id
        ? { ...row, mustChangePassword: true, hasTemporaryPassword: true, activatedAt: null, temporaryPasswordExpiresAt: data.temporaryPasswordExpiresAt } : row));
      setRevision(current => current + 1);
      toast('Temporary password generated');
    } catch (cause) {
      setError(msg(cause));
    } finally {
      setGenerating(false);
    }
  };

  const hidePassword = (id) => setRevealed(current => {
    const next = { ...current };
    delete next[id];
    return next;
  });

  const readPassword = async (id) => {
    try {
      return (await api.get(`/admin/respondents/${id}/temporary-password`)).data;
    } catch (cause) {
      hidePassword(id);
      setRevision(current => current + 1);
      toast(msg(cause));
      return null;
    }
  };

  const revealPassword = async (id) => {
    const credential = await readPassword(id);
    if (credential) setRevealed(current => ({ ...current, [id]: credential }));
  };

  const copy = async (id) => {
    const credential = await readPassword(id);
    if (!credential) return;
    try {
      await navigator.clipboard.writeText(credential.temporaryPassword);
      toast('Temporary password copied');
    } catch {
      toast('Could not copy password');
    }
  };

  const visibleRows = rows?.filter(row => disabled || status === 'All statuses' || accountStatus(row) === status)
    .filter(row => !importedRespondents || importedIds.has(row.id))
    .sort(respondentSorts.find(item => item.value === sort).compare);
  const filtering = query.trim() || (!disabled && status !== 'All statuses');

  const exportPendingPasswords = async () => {
    if (!confirm('Download recoverable temporary passwords? Store and share this CSV securely.')) return;
    setExporting(true);
    try {
      const response = await api.get('/admin/respondents/export/pending-passwords', { responseType: 'blob' });
      const url = URL.createObjectURL(response.data);
      const link = document.createElement('a');
      link.href = url;
      link.download = 'pending-temporary-passwords.csv';
      document.body.appendChild(link);
      link.click();
      link.remove();
      setTimeout(() => URL.revokeObjectURL(url), 1000);
      toast('Pending password CSV downloaded');
    } catch (cause) {
      toast(msg(cause));
    } finally {
      setExporting(false);
    }
  };

  return (
    <>
      <AdminBar active="respondents" />
      <main className="page admin-list-page">
        <AdminListToolbar title="Respondents" otherView="Disabled" alternate={disabled} onViewChange={changeFilter}
          viewDisabled={generating} searchLabel="Search name or email" query={query} onSearch={setQuery}
          action={<div className="row respondent-list-actions"><button className="link-btn" disabled={exporting} onClick={exportPendingPasswords}>{exporting ? 'Preparing CSV…' : 'Export pending passwords ↓'}</button><Link className="btn-solid" to="/admin/respondents/new">+ Add respondent</Link></div>}>
          {!disabled && <AdminListFilter type="status" label="Status" defaultValue="All statuses" value={status} items={accountStatuses} onChange={setStatus} />}
          <AdminListFilter type="sort" label="Sort" defaultValue="name" value={sort} items={respondentSorts} onChange={setSort} />
        </AdminListToolbar>
        {importedRespondents && <div className="respondent-import-summary" role="status">
          <span>{importedRespondents.length} {importedRespondents.length === 1 ? 'respondent' : 'respondents'} imported. Temporary passwords are masked below.</span>
          <button className="link-btn" onClick={() => navigate('/admin/respondents', { replace: true, state: null })}>Show all respondents</button>
        </div>}
        {error && <p className="error-text respondents-error">{error}</p>}
        {visibleRows === undefined ? <p className="muted">Loading</p> : visibleRows.length === 0 ? (
          <p className="respondents-empty muted">{filtering ? 'No respondents match these filters.' : disabled ? 'No disabled respondents.' : 'No active respondents.'}</p>
        ) : (
          <TableScroll label="Respondents table" pinFirst>
              <table className="table respondents-table">
                <thead><tr><th>Name</th><th>Email</th><th>Account status</th><th>Last sign-in</th><th>Temporary password</th><th>Actions</th></tr></thead>
                <tbody>{visibleRows.map((row) => {
                  const available = !disabled && row.hasTemporaryPassword;
                  const credential = available && sameExpiry(row, revealed[row.id]) ? revealed[row.id] : null;
                  const visibilityLabel = credential ? 'Hide temporary password' : 'Show temporary password';
                  const expired = passwordExpired(row);
                  const actions = [{ label: 'View account', run: () => { setChangeError(''); setDialog({ row, view: true }); } }];
                  if (!disabled && !generating) actions.push({ label: row.mustChangePassword ? 'Generate temporary password' : 'Reset password', run: () => regenerate(row) });
                  actions.push({ label: disabled ? 'Re-enable account' : 'Disable account', danger: !disabled, run: () => { setChangeError(''); setDialog({ row, delete: false }); } });
                  if (disabled) actions.push({ label: 'Delete permanently', danger: true, run: () => { setChangeError(''); setDialog({ row, delete: true }); } });
                  return <tr key={row.id}>
                      <td><span className="table-identity" title={row.name}>{row.name}</span></td>
                      <td>
                        <span className="mono table-identity" title={row.email}>{row.email}</span>
                        <div className="respondent-table-date" title={fmt(row.createdAt)}>Created <time dateTime={row.createdAt}>{fmt(row.createdAt)}</time></div>
                      </td>
                      <td>
                        {disabled ? 'Disabled' : accountStatus(row)}
                        {!disabled && !row.mustChangePassword && row.activatedAt && <div className="respondent-table-date">Since <time dateTime={row.activatedAt}>{fmt(row.activatedAt)}</time></div>}
                      </td>
                      <td>{row.lastLoginAt ? <time className="respondent-table-date" dateTime={row.lastLoginAt}>{fmt(row.lastLoginAt)}</time> : <span className="muted">Never</span>}</td>
                      <td>
                        {available && <div className="respondent-password-controls">
                          <code className="mono">{credential ? credential.temporaryPassword : <span role="img" aria-label="Password masked">{'\u2022'.repeat(24)}</span>}</code>
                          <button type="button" className="respondent-password-icon" aria-label={visibilityLabel} title={visibilityLabel} onClick={() => credential ? hidePassword(row.id) : revealPassword(row.id)}>
                            <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.5" aria-hidden="true">
                              <path d="M2 12s3.5-6 10-6 10 6 10 6-3.5 6-10 6S2 12 2 12Z" /><circle cx="12" cy="12" r="2.5" />
                              {credential && <path d="m3 3 18 18" />}
                            </svg>
                          </button>
                          <button type="button" className="respondent-password-icon" aria-label="Copy temporary password" title="Copy temporary password" onClick={() => copy(row.id)}>
                            <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.5" aria-hidden="true">
                              <rect x="8" y="8" width="12" height="12" /><path d="M16 8V4H4v12h4" />
                            </svg>
                          </button>
                        </div>}
                        {!disabled && row.mustChangePassword ? <span className="respondent-table-date">{expired ? 'Expired' : 'Expires'} {fmt(row.temporaryPasswordExpiresAt)}</span> : '—'}
                      </td>
                      <td><RecordActions label={row.email} actions={actions} /></td>
                    </tr>;
                })}</tbody>
              </table>
          </TableScroll>
        )}
      </main>
      {dialog && <RecordDialog title={dialog.view ? 'Respondent account' : dialog.delete ? 'Delete respondent permanently?' : disabled ? 'Re-enable account?' : 'Disable account?'}
        confirmLabel={dialog.view ? undefined : dialog.delete ? 'Delete permanently' : disabled ? 'Re-enable account' : 'Disable account'} danger={dialog.delete || !disabled}
        pending={changing} error={changeError} onConfirm={changeStatus} onClose={() => setDialog(null)}>
        <p className="admin-record-dialog-subject"><strong>{dialog.row.name}</strong><br />{dialog.row.email}</p>
        {dialog.view ? <dl>
          <dt className="eyebrow">Account status</dt><dd>{disabled ? 'Disabled' : accountStatus(dialog.row)}</dd>
          <dt className="eyebrow">Created</dt><dd>{fmt(dialog.row.createdAt)}</dd>
          <dt className="eyebrow">Last sign-in</dt><dd>{dialog.row.lastLoginAt ? fmt(dialog.row.lastLoginAt) : 'Never'}</dd>
          {dialog.row.activatedAt && <><dt className="eyebrow">Activated</dt><dd>{fmt(dialog.row.activatedAt)}</dd></>}
          {dialog.row.temporaryPasswordExpiresAt && <><dt className="eyebrow">Temporary password expires</dt><dd>{fmt(dialog.row.temporaryPasswordExpiresAt)}</dd></>}
        </dl> : <p className="muted">{dialog.delete
          ? 'This permanently removes the respondent account, assignments, refresh sessions, submissions, answers, and response history. This cannot be undone.'
          : disabled
            ? 'The respondent can sign in and access available assessments again.'
            : 'The respondent loses access. Their assignments and past submissions are kept.'}</p>}
      </RecordDialog>}
    </>
  );
}
