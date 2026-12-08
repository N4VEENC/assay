import { useEffect, useMemo, useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import { api, msg } from '../api';
import { AdminBar, toast } from '../components.jsx';

const emailKey = (person) => person.email.trim().toLowerCase();
const sameEmails = (left, right) => left.length === right.length
  && left.every((person) => right.some((item) => emailKey(item) === emailKey(person)));
const matches = (person, query) => !query
  || `${person.name || ''} ${person.email}`.toLowerCase().includes(query.trim().toLowerCase());

export default function Audience() {
  const { id } = useParams();
  const [form, setForm] = useState(null);
  const [respondents, setRespondents] = useState([]);
  const [selected, setSelected] = useState([]);
  const [saved, setSaved] = useState([]);
  const [availableQuery, setAvailableQuery] = useState('');
  const [selectedQuery, setSelectedQuery] = useState('');
  const [loading, setLoading] = useState(true);
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState('');

  const load = async () => {
    setLoading(true);
    setError('');
    try {
      const [builder, assignments, accounts] = await Promise.all([
        api.get(`/forms/${id}/builder`),
        api.get(`/forms/${id}/assignments`),
        api.get('/admin/respondents'),
      ]);
      const people = accounts.data;
      const assigned = assignments.data.map((assignment) => {
        const account = people.find((person) => emailKey(person) === assignment.email.toLowerCase());
        return account
          ? { ...account, registered: true }
          : { id: `legacy-${assignment.email}`, name: assignment.email, email: assignment.email, registered: false };
      });
      setForm(builder.data.form);
      setRespondents(people);
      setSelected(assigned);
      setSaved(assigned);
    } catch (cause) {
      setError(msg(cause));
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => { load(); }, [id]);

  const available = useMemo(() => respondents
    .filter((person) => !selected.some((item) => emailKey(item) === emailKey(person)))
    .filter((person) => matches(person, availableQuery))
    .sort((a, b) => a.name.localeCompare(b.name)), [respondents, selected, availableQuery]);
  const visibleSelected = selected.filter((person) => matches(person, selectedQuery));
  const hasUnresolved = selected.some((person) => person.registered === false);
  const dirty = !sameEmails(selected, saved);
  const readOnly = form?.displayStatus === 'ARCHIVED';
  const confirmNavigation = (event) => {
    const modifiedClick = event.button !== 0 || event.metaKey || event.ctrlKey || event.shiftKey || event.altKey;
    const samePath = event.currentTarget.pathname === window.location.pathname;
    if (dirty && !modifiedClick && !samePath && !window.confirm('Discard unsaved audience changes?')) event.preventDefault();
  };

  useEffect(() => {
    if (!dirty) return undefined;
    const warn = (event) => { event.preventDefault(); event.returnValue = ''; };
    window.addEventListener('beforeunload', warn);
    return () => window.removeEventListener('beforeunload', warn);
  }, [dirty]);

  const save = async () => {
    setSaving(true);
    try {
      await api.put(`/forms/${id}/assignments`, { emails: selected.map((person) => person.email) });
      setSaved(selected);
      setError('');
      toast('Audience saved');
    } catch (cause) {
      setError(msg(cause));
    } finally {
      setSaving(false);
    }
  };

  const add = (person) => setSelected((current) => [person, ...current]);
  const remove = (person) => setSelected((current) => current.filter((item) => emailKey(item) !== emailKey(person)));

  return <>
    <AdminBar id={id} active="audience" onNavigate={confirmNavigation} />
    <main className="page audience-page">
      <div className="toolbar audience-toolbar">
        <div><span className="eyebrow">Audience · {selected.length} selected{dirty ? ' · Unsaved changes' : ''}</span><h1 className="h2">{form?.title || 'Form audience'}</h1></div>
        <div className="row">
          <Link className="link-btn" to={`/admin/forms/${id}/builder`} onClick={confirmNavigation}>Back to builder</Link>
          <button className="btn-solid" disabled={!dirty || saving || loading || readOnly || hasUnresolved} onClick={save}>
            {saving ? 'Saving…' : 'Save audience'}
          </button>
        </div>
      </div>
      <p className="muted audience-intro">{selected.length === 0
        ? 'No respondents selected. Anyone with the link can respond.'
        : 'Only selected respondents can open this assessment.'}</p>
      {readOnly && <p className="muted audience-notice">Archived forms cannot be changed.</p>}
      {hasUnresolved && <p className="error-text audience-notice">Remove accounts that are no longer active before saving.</p>}
      {error && <p className="error-text audience-notice" role="alert">{error}</p>}
      {loading ? <p className="muted audience-state">Loading respondents…</p> : error ? <button className="link-btn" onClick={load}>Try again</button> : <div className="audience-columns">
        <section className="audience-pane" aria-labelledby="available-respondents-title">
          <header className="audience-pane__head">
            <h2 id="available-respondents-title" className="h3">Available respondents</h2>
            <span className="eyebrow">{available.length} available</span>
          </header>
          <div className="audience-search"><label className="field-label" htmlFor="audience-available-search">Search available</label>
            <label className="admin-list-search audience-search__control">
              <svg className="admin-list-icon" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.5" aria-hidden="true"><path d="m20 20-4.5-4.5M17 11a6 6 0 1 1-12 0 6 6 0 0 1 12 0Z" /></svg>
              <input id="audience-available-search" type="search" aria-label="Search available respondents" value={availableQuery} placeholder="Name or email" onChange={(event) => setAvailableQuery(event.target.value)} />
            </label>
          </div>
          <div className="audience-list" aria-live="polite">
            {available.map((person) => <div className="audience-row" key={person.id}>
              <span className="audience-row__identity"><b>{person.name}</b><small className="mono muted">{person.email}</small></span>
              {!readOnly && <button className="link-btn" type="button" onClick={() => add(person)}>Add</button>}
            </div>)}
            {available.length === 0 && <p className="muted audience-empty">{availableQuery ? 'No matching respondents.' : 'No respondents available.'}</p>}
          </div>
        </section>
        <section className="audience-pane" aria-labelledby="selected-respondents-title">
          <header className="audience-pane__head">
            <h2 id="selected-respondents-title" className="h3">Selected respondents</h2>
            <span className="eyebrow">{selected.length} selected</span>
          </header>
          <div className="audience-search"><label className="field-label" htmlFor="audience-selected-search">Search selected</label>
            <label className="admin-list-search audience-search__control">
              <svg className="admin-list-icon" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.5" aria-hidden="true"><path d="m20 20-4.5-4.5M17 11a6 6 0 1 1-12 0 6 6 0 0 1 12 0Z" /></svg>
              <input id="audience-selected-search" type="search" aria-label="Search selected respondents" value={selectedQuery} placeholder="Name or email" onChange={(event) => setSelectedQuery(event.target.value)} />
            </label>
          </div>
          <div className="audience-list" aria-live="polite">
            {visibleSelected.map((person) => <div className="audience-row" key={emailKey(person)}>
              <span className="audience-row__identity"><b>{person.name || person.email}</b><small className="mono muted">{person.email}</small>
                {person.registered === false && <small className="is-bad">Account not active.</small>}
              </span>
              {!readOnly && <button className="link-btn link-btn--danger" type="button" onClick={() => remove(person)}>Remove</button>}
            </div>)}
            {visibleSelected.length === 0 && <p className="muted audience-empty">{selectedQuery ? 'No matching selected respondents.' : 'No respondents selected.'}</p>}
          </div>
        </section>
      </div>}
    </main>
  </>;
}
