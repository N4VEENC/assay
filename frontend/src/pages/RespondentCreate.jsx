import { useState } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import { api, msg } from '../api';
import { AdminBar, fmt, toast } from '../components.jsx';
import TableScroll from '../components/TableScroll.jsx';

export default function RespondentCreate() {
  const navigate = useNavigate();
  const [form, setForm] = useState({ name: '', email: '' });
  const [credential, setCredential] = useState(null);
  const [error, setError] = useState('');
  const [saving, setSaving] = useState(false);
  const [file, setFile] = useState(null);
  const [importErrors, setImportErrors] = useState([]);
  const [importError, setImportError] = useState('');
  const [importing, setImporting] = useState(false);
  const [exporting, setExporting] = useState(false);

  const create = async (event) => {
    event.preventDefault();
    setError('');
    setSaving(true);
    try {
      const { data } = await api.post('/admin/respondents', form);
      setCredential(data);
      setForm({ name: '', email: '' });
    } catch (cause) {
      setError(msg(cause));
    } finally {
      setSaving(false);
    }
  };

  const copy = async () => {
    try {
      await navigator.clipboard.writeText(credential.temporaryPassword);
      toast('Temporary password copied');
    } catch {
      toast('Could not copy password');
    }
  };

  const importCsv = async (event) => {
    event.preventDefault();
    setImportErrors([]);
    setImportError('');
    if (!file) { setImportError('Choose a CSV file.'); return; }
    setImporting(true);
    try {
      const body = new FormData();
      body.append('file', file);
      const { data } = await api.post('/admin/respondents/import', body);
      navigate('/admin/respondents', { state: { importedRespondents: data.respondents } });
    } catch (cause) {
      const details = cause.response?.data?.importErrors;
      if (Array.isArray(details)) setImportErrors(details);
      else setImportError(msg(cause));
    } finally {
      setImporting(false);
    }
  };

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
      <main className="page respondent-create-page">
        <div className="toolbar respondent-create-toolbar">
          <div>
            <span className="eyebrow">Respondents</span>
            <h1 className="h2">Add respondent</h1>
          </div>
          <div className="row respondent-create-toolbar-actions">
            <button type="button" className="link-btn" disabled={exporting} onClick={exportPendingPasswords}>{exporting ? 'Preparing CSV…' : 'Export pending passwords'}</button>
            <Link className="link-btn" to="/admin/respondents">Back to respondents</Link>
          </div>
        </div>

        <div className="respondent-create-options">
          <section className="respondent-create-method" aria-labelledby="respondent-manual-title">
            <div className="respondent-create-method__heading">
              <span className="eyebrow">Manual</span>
              <h2 id="respondent-manual-title" className="h3">Create one account</h2>
            </div>
            {credential ? (
              <section className="respondent-create-success" aria-live="polite">
                <div className="respondent-create-success__heading">
                  <span className="status-dot status-dot--ok" aria-hidden="true" />
                  <div>
                    <h3 className="h3">Account created</h3>
                    <p className="muted">{credential.name} must set a new password at first sign in.</p>
                  </div>
                </div>
                <div className="respondent-create-success__credential">
                  <span className="field-label">Temporary password Â· expires {fmt(credential.temporaryPasswordExpiresAt)}</span>
                  <code className="temporary-password-value">{credential.temporaryPassword}</code>
                </div>
                <div className="row respondent-create-success__actions">
                  <button className="btn-solid" onClick={copy}>Copy password</button>
                  <Link className="link-btn" to="/admin/respondents">Respondent list</Link>
                  <button className="link-btn" onClick={() => setCredential(null)}>Add another</button>
                </div>
              </section>
            ) : (
              <form className="respondent-create-form" onSubmit={create}>
                <p className="muted respondent-create-intro">Temporary passwords expire after 48 hours.</p>
                <div className="field-grid">
                  <label><span className="field-label">Name</span><input autoComplete="name" value={form.name} onChange={(e) => setForm({ ...form, name: e.target.value })} required /></label>
                  <label><span className="field-label">Email</span><input type="email" autoComplete="email" value={form.email} onChange={(e) => setForm({ ...form, email: e.target.value })} required /></label>
                </div>
                {error && <p className="error-text respondents-error" role="alert">{error}</p>}
                <div className="row respondent-create-actions">
                  <button className="btn-solid" disabled={saving}>{saving ? 'Creating…' : 'Create account'}</button>
                </div>
              </form>
            )}
          </section>

          <section className="respondent-create-method" aria-labelledby="respondent-bulk-import-title">
            <div className="respondent-create-method__heading">
              <span className="eyebrow">CSV import</span>
              <h2 id="respondent-bulk-import-title" className="h3">Create several accounts</h2>
            </div>
            <form className="respondent-import-form" onSubmit={importCsv}>
              <p className="muted respondent-create-intro">Name and email columns accept common header variants. Extra columns are ignored.</p>
              <span className="field-label">CSV file</span>
              <label className="respondent-import-file-control" htmlFor="respondent-csv">
                <input id="respondent-csv" type="file" aria-label="CSV file" accept=".csv,text/csv" onChange={event => {
                  setFile(event.target.files?.[0] || null);
                  setImportErrors([]);
                  setImportError('');
                }} />
                <span className="respondent-import-file-control__action">Choose CSV</span>
                <span className="respondent-import-file-control__name mono muted">{file?.name || 'No file chosen'}</span>
              </label>
              {importError && <p className="error-text respondents-error" role="alert">{importError}</p>}
              {importErrors.length > 0 && <section className="respondent-import-results" aria-labelledby="respondent-import-results-title" role="alert">
                <div className="respondent-import-results__heading">
                  <h3 id="respondent-import-results-title" className="h3">Import not completed</h3>
                  <span className="mono is-bad">{importErrors.length} {importErrors.length === 1 ? 'issue' : 'issues'}</span>
                </div>
                <TableScroll label="CSV import errors">
                  <table className="table respondent-import-table">
                    <thead><tr><th>Row</th><th>Column</th><th>Problem</th></tr></thead>
                    <tbody>{importErrors.map((item, index) => <tr key={`${item.row}-${item.column}-${index}`}>
                      <td className="mono">{item.row ?? '—'}</td>
                      <td>{item.column || 'CSV'}</td>
                      <td className="table-prose">{item.message}</td>
                    </tr>)}</tbody>
                  </table>
                </TableScroll>
                <p className="muted respondent-import-results__note">Nothing was created. Fix these rows and try again.</p>
              </section>}
              <div className="row respondent-create-actions">
                <button className="btn-solid" disabled={importing || !file}>{importing ? 'Importing…' : 'Import respondents'}</button>
              </div>
            </form>
          </section>
        </div>
      </main>
    </>
  );
}
