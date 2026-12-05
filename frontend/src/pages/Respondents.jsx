import { useEffect, useRef, useState } from 'react';
import { Link } from 'react-router-dom';
import { api, msg } from '../api';
import { AdminBar, fmt, toast } from '../components.jsx';

let newCredential;

export function transferRespondentCredential(event, credential) {
  if (!event.defaultPrevented && event.button === 0 && !event.ctrlKey && !event.metaKey && !event.shiftKey && !event.altKey) {
    newCredential = credential;
  }
}

export function Respondents() {
  const [rows, setRows] = useState(null);
  const [query, setQuery] = useState('');
  const [credentials, setCredentials] = useState(() => newCredential ? { [newCredential.id]: newCredential } : {});
  const [generating, setGenerating] = useState(false);
  const [error, setError] = useState('');
  const [scroll, setScroll] = useState({ overflow: false, more: false });
  const tableWrap = useRef(null);

  useEffect(() => { newCredential = undefined; }, []);

  const updateScroll = () => {
    const element = tableWrap.current;
    if (!element) return;
    const remaining = element.scrollWidth - element.clientWidth;
    setScroll({ overflow: remaining > 1, more: remaining - element.scrollLeft > 1 });
  };

  useEffect(() => {
    const element = tableWrap.current;
    if (!element) return;
    updateScroll();
    const observer = new ResizeObserver(updateScroll);
    observer.observe(element);
    observer.observe(element.firstElementChild);
    return () => observer.disconnect();
  }, [rows]);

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
    const action = respondent.mustChangePassword ? 'Generate a new temporary password' : 'Reset the password';
    if (!confirm(`${action} for ${respondent.name} (${respondent.email})? Their current password will stop working, and they?ll need to choose a new one after signing in with the temporary password.`)) return;
    setGenerating(true);
    try {
      const { data } = await api.post(`/admin/respondents/${respondent.id}/temporary-password`);
      setCredentials(current => ({ ...current, [respondent.id]: data }));
      await load();
    } catch (cause) {
      setError(msg(cause));
    } finally {
      setGenerating(false);
    }
  };

  const copy = async (credential) => {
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

        <div className="respondent-search">
          <label className="field-label" htmlFor="respondent-search">Search respondents</label>
          <input id="respondent-search" type="search" value={query} onChange={(e) => setQuery(e.target.value)} placeholder="Name or email" />
        </div>
        {error && <p className="error-text respondents-error">{error}</p>}
        {rows === null ? <p className="muted">Loading</p> : rows.length === 0 ? (
          <p className="respondents-empty muted">{query ? 'No respondents match this search.' : 'No respondents yet.'}</p>
        ) : (
          <>
            {scroll.overflow && <div className="respondents-scroll-control">
              {scroll.more && <button className="link-btn link-btn--quiet" onClick={() => {
                const element = tableWrap.current;
                element.scrollLeft += element.clientWidth / 2;
                element.focus({ preventScroll: true });
              }}>Scroll for more <span aria-hidden="true">→</span></button>}
            </div>}
            <div className={`table-wrap respondents-table-wrap${scroll.overflow ? ' is-scrollable' : ''}`} ref={tableWrap} onScroll={updateScroll} tabIndex={scroll.overflow ? 0 : undefined} role="region" aria-label="Respondents table">
              <table className="table respondents-table">
                <thead><tr><th>Name</th><th>Email</th><th>Account status</th><th>Temporary password</th><th>Action</th></tr></thead>
                <tbody>{rows.map((row) => {
                  const issued = credentials[row.id];
                  const expiry = Date.parse(row.temporaryPasswordExpiresAt);
                  const credential = row.mustChangePassword && issued && expiry > Date.now() && expiry === Date.parse(issued.temporaryPasswordExpiresAt) ? issued : null;
                  const visibilityLabel = credential?.visible ? 'Hide temporary password' : 'Show temporary password';
                  return <tr key={row.id}>
                      <td title={row.name}>{row.name}</td>
                      <td>
                        <span className="mono">{row.email}</span>
                        <div className="respondent-table-date">Created <time dateTime={row.createdAt}>{fmt(row.createdAt)}</time></div>
                      </td>
                      <td>
                        {row.mustChangePassword ? 'Password change required' : 'Active'}
                        {!row.mustChangePassword && row.activatedAt && <div className="respondent-table-date">Since <time dateTime={row.activatedAt}>{fmt(row.activatedAt)}</time></div>}
                        <div className="respondent-table-date">Last sign-in: {row.lastLoginAt ? <time dateTime={row.lastLoginAt}>{fmt(row.lastLoginAt)}</time> : 'Never'}</div>
                      </td>
                      <td>
                        {credential && <div className="respondent-password-controls">
                          <code className="mono">{credential.visible ? credential.temporaryPassword : <span role="img" aria-label="Password masked">{'•'.repeat(credential.temporaryPassword.length)}</span>}</code>
                          <button type="button" className="respondent-password-icon" aria-label={visibilityLabel} title={visibilityLabel} onClick={() => setCredentials(current => ({ ...current, [row.id]: { ...credential, visible: !credential.visible } }))}>
                            <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.5" aria-hidden="true">
                              <path d="M2 12s3.5-6 10-6 10 6 10 6-3.5 6-10 6S2 12 2 12Z" /><circle cx="12" cy="12" r="2.5" />
                              {credential.visible && <path d="m3 3 18 18" />}
                            </svg>
                          </button>
                          <button type="button" className="respondent-password-icon" aria-label="Copy temporary password" title="Copy temporary password" onClick={() => copy(credential)}>
                            <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.5" aria-hidden="true">
                              <rect x="8" y="8" width="12" height="12" /><path d="M16 8V4H4v12h4" />
                            </svg>
                          </button>
                        </div>}
                        {row.mustChangePassword ? <span className="respondent-table-date">Expires {fmt(row.temporaryPasswordExpiresAt)}</span> : '—'}
                      </td>
                      <td><button className="link-btn" disabled={generating} onClick={() => regenerate(row)}>{row.mustChangePassword ? 'Generate temporary password' : 'Reset password'}</button></td>
                    </tr>;
                })}</tbody>
              </table>
            </div>
          </>
        )}
      </main>
    </>
  );
}
