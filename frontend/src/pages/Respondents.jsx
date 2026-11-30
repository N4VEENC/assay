import { useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import { api, msg } from '../api';
import { AdminBar, fmt, toast } from '../components.jsx';

export function Respondents() {
  const [rows, setRows] = useState(null);
  const [query, setQuery] = useState('');
  const [credential, setCredential] = useState(null);
  const [error, setError] = useState('');

  const load = async (q = query) => {
    try {
      const { data } = await api.get('/admin/respondents', { params: { q } });
      setRows(data);
      setError('');
    } catch (cause) {
      setRows([]);
      setError(msg(cause));
    }
  };

  useEffect(() => {
    const timer = setTimeout(() => load(query), 180);
    return () => clearTimeout(timer);
  }, [query]);

  const regenerate = async (respondent) => {
    if (!confirm(`Generate a new temporary password for ${respondent.name}? Their current password will stop working.`)) return;
    try {
      const { data } = await api.post(`/admin/respondents/${respondent.id}/temporary-password`);
      setCredential(data);
      await load();
    } catch (cause) {
      setError(msg(cause));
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

  return (
    <>
      <AdminBar active="respondents" />
      <main className="page respondents-page">
        <div className="toolbar">
          <h1 className="h2">Respondents</h1>
          <Link className="btn-solid" to="/admin/respondents/new">+ Add respondent</Link>
        </div>

        {credential && <section className="temporary-password-result" aria-live="polite">
          <div><span className="eyebrow">Temporary password · {credential.name}</span><p className="muted">Share it with the respondent. It expires {fmt(credential.temporaryPasswordExpiresAt)}.</p></div>
          <code className="temporary-password-value">{credential.temporaryPassword}</code>
          <div className="row"><button className="link-btn" onClick={copy}>Copy password</button><button className="link-btn" onClick={() => setCredential(null)}>Hide</button></div>
        </section>}

        <div className="respondent-search">
          <label className="field-label" htmlFor="respondent-search">Search respondents</label>
          <input id="respondent-search" type="search" value={query} onChange={(e) => setQuery(e.target.value)} placeholder="Name or email" />
        </div>
        {error && <p className="error-text respondents-error">{error}</p>}
        {rows === null ? <p className="muted">Loading</p> : rows.length === 0 ? (
          <p className="respondents-empty muted">{query ? 'No respondents match this search.' : 'No respondents yet.'}</p>
        ) : (
          <div className="table-wrap respondents-table-wrap">
            <table className="table respondents-table">
              <thead><tr><th>Name</th><th>Email</th><th>Account status</th><th>Temporary password expires</th><th>Action</th></tr></thead>
              <tbody>{rows.map((row) => <tr key={row.id}>
                <td>{row.name}</td>
                <td className="mono">{row.email}</td>
                <td>{row.mustChangePassword ? 'Password change required' : 'Active'}</td>
                <td className="mono">{row.mustChangePassword ? fmt(row.temporaryPasswordExpiresAt) : '—'}</td>
                <td><button className="link-btn" onClick={() => regenerate(row)}>Generate temporary password</button></td>
              </tr>)}</tbody>
            </table>
          </div>
        )}
      </main>
    </>
  );
}
