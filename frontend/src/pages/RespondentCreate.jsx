import { useState } from 'react';
import { Link } from 'react-router-dom';
import { api, msg } from '../api';
import { AdminBar, fmt, toast } from '../components.jsx';
import { transferRespondentCredential } from './Respondents.jsx';

export default function RespondentCreate() {
  const [form, setForm] = useState({ name: '', email: '' });
  const [credential, setCredential] = useState(null);
  const [error, setError] = useState('');
  const [saving, setSaving] = useState(false);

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

  return (
    <>
      <AdminBar active="respondents" />
      <main className="page respondent-create-page">
        <div className="toolbar respondent-create-toolbar">
          <div>
            <span className="eyebrow">Respondents</span>
            <h1 className="h2">Add respondent</h1>
          </div>
          <Link className="link-btn" to="/admin/respondents">Back to respondents</Link>
        </div>

        {credential ? (
          <section className="respondent-create-success" aria-live="polite">
            <div className="respondent-create-success__heading">
              <span className="status-dot status-dot--ok" aria-hidden="true" />
              <div>
                <h2 className="h3">Account created</h2>
                <p className="muted">{credential.name} can sign in with this temporary password. They must choose a new password on first sign in.</p>
              </div>
            </div>
            <div className="respondent-create-success__credential">
              <span className="field-label">Temporary password · expires {fmt(credential.temporaryPasswordExpiresAt)}</span>
              <code className="temporary-password-value">{credential.temporaryPassword}</code>
            </div>
            <div className="row respondent-create-success__actions">
              <button className="btn-solid" onClick={copy}>Copy password</button>
              <Link className="link-btn" to="/admin/respondents" onClick={(event) => transferRespondentCredential(event, credential)}>View respondent list</Link>
              <button className="link-btn" onClick={() => setCredential(null)}>Add another</button>
            </div>
          </section>
        ) : (
          <form className="respondent-create-form" onSubmit={create}>
            <p className="muted respondent-create-intro">Create a respondent account. Share the temporary password directly; it expires in 48 hours.</p>
            <div className="field-grid">
              <label><span className="field-label">Name</span><input autoComplete="name" value={form.name} onChange={(e) => setForm({ ...form, name: e.target.value })} required /></label>
              <label><span className="field-label">Email</span><input type="email" autoComplete="email" value={form.email} onChange={(e) => setForm({ ...form, email: e.target.value })} required /></label>
            </div>
            {error && <p className="error-text respondents-error" role="alert">{error}</p>}
            <div className="row respondent-create-actions">
              <button className="btn-solid" disabled={saving}>{saving ? 'Creating…' : 'Create account'}</button>
              <span className="muted">The temporary password is shown once.</span>
            </div>
          </form>
        )}
      </main>
    </>
  );
}
