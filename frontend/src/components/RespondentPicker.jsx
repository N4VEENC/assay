import { useEffect, useState } from 'react';

export default function RespondentPicker({ options, selected, onChange }) {
  const [query, setQuery] = useState('');
  const [open, setOpen] = useState(false);
  const [active, setActive] = useState(0);
  const matches = options
    .filter((user) => !selected.some((person) => person.email.toLowerCase() === user.email.toLowerCase()))
    .filter((user) => !query || `${user.name} ${user.email}`.toLowerCase().includes(query.trim().toLowerCase()))
    .slice(0, 8);

  useEffect(() => {
    const close = (event) => { if (!event.target.closest('.respondent-picker')) setOpen(false); };
    const key = (event) => { if (event.key === 'Escape') setOpen(false); };
    document.addEventListener('click', close);
    document.addEventListener('keydown', key);
    return () => { document.removeEventListener('click', close); document.removeEventListener('keydown', key); };
  }, []);

  const choose = (user) => {
    onChange([...selected, user]);
    setQuery('');
    setActive(0);
    setOpen(false);
  };

  const keyDown = (event) => {
    if (event.key === 'ArrowDown') { event.preventDefault(); setOpen(true); setActive((index) => Math.min(matches.length - 1, index + 1)); }
    if (event.key === 'ArrowUp') { event.preventDefault(); setActive((index) => Math.max(0, index - 1)); }
    if (event.key === 'Enter' && open && matches.length) { event.preventDefault(); choose(matches[Math.min(active, matches.length - 1)]); }
    if (event.key === 'Escape') setOpen(false);
  };

  return (
    <div className="dd respondent-picker">
      <label className="field-label" htmlFor="respondent-picker-input">Assigned respondents</label>
      <input id="respondent-picker-input" className="respondent-picker__input" role="combobox" aria-autocomplete="list"
        aria-expanded={open && matches.length > 0} aria-controls="respondent-picker-options"
        aria-activedescendant={open && matches.length ? `respondent-option-${active}` : undefined}
        value={query} placeholder="Type a name or email" onFocus={() => { setOpen(true); setActive(0); }}
        onChange={(event) => { setQuery(event.target.value); setOpen(true); setActive(0); }} onKeyDown={keyDown} />
      {open && matches.length > 0 && <div id="respondent-picker-options" className="dd__menu respondent-picker__menu" role="listbox">
        {matches.map((user, index) => <button type="button" role="option" aria-selected={index === active}
          id={`respondent-option-${index}`} key={user.id} className={'dd__item respondent-picker__option' + (index === active ? ' is-selected' : '')}
          onMouseEnter={() => setActive(index)} onClick={() => choose(user)}>
          <span>{user.name}</span><small className="mono muted">{user.email}</small>
        </button>)}
      </div>}
      {open && query && matches.length === 0 && <p className="respondent-picker__no-results muted">No matching respondents.</p>}
      <div className="respondent-selection-list" aria-live="polite">
        {selected.map((person) => <div className="respondent-selection" key={person.email.toLowerCase()}>
          <span className="respondent-selection__identity"><b>{person.name || person.email}</b><small className="mono muted">{person.email}</small>
            {person.registered === false && <small className="is-bad">Account not found. Create the respondent account or remove this assignment.</small>}
          </span>
          <button type="button" className="link-btn link-btn--danger" aria-label={`Remove ${person.email}`} onClick={() => onChange(selected.filter((item) => item.email.toLowerCase() !== person.email.toLowerCase()))}>Remove</button>
        </div>)}
      </div>
    </div>
  );
}
