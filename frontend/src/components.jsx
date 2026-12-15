import { useEffect, useRef, useState } from 'react';
import { Link } from 'react-router-dom';
import { useAuth } from './auth.jsx';

export const toast = (m) => window.dispatchEvent(new CustomEvent('toast', { detail: m }));
export const getLayoutScale = () => Number(getComputedStyle(document.body).zoom) || 1;
export function Toast() {
  const [m, setM] = useState('');
  useEffect(() => {
    let t;
    const f = (e) => { setM(e.detail); clearTimeout(t); t = setTimeout(() => setM(''), 2200); };
    window.addEventListener('toast', f);
    return () => { clearTimeout(t); window.removeEventListener('toast', f); };
  }, []);
  return <div className={'toast' + (m ? ' is-visible' : '')} role="status" aria-atomic="true">{m}</div>;
}

export const Switch = ({ on, onClick }) => <button className={'switch' + (on ? ' is-on' : '')} onClick={onClick}><i /></button>;

export function DD({ value, items, onChange, label, ariaLabel, triggerText, triggerIcon }) {
  const [open, setOpen] = useState(false);
  const ref = useRef(null);
  const instance = useRef(Symbol('dd'));

  useEffect(() => {
    const closeOutside = (event) => {
      if (ref.current && !ref.current.contains(event.target)) setOpen(false);
    };
    const closeOther = (event) => {
      if (event.detail !== instance.current) setOpen(false);
    };
    const closeEscape = (event) => {
      if (event.key === 'Escape') setOpen(false);
    };

    document.addEventListener('click', closeOutside);
    document.addEventListener('assay-dd-open', closeOther);
    document.addEventListener('keydown', closeEscape);
    return () => {
      document.removeEventListener('click', closeOutside);
      document.removeEventListener('assay-dd-open', closeOther);
      document.removeEventListener('keydown', closeEscape);
    };
  }, []);

  const toggle = () => {
    setOpen((current) => {
      const next = !current;
      if (next) document.dispatchEvent(new CustomEvent('assay-dd-open', { detail: instance.current }));
      return next;
    });
  };

  const item = items.find((x) => x.value === value);
  const currentLabel = item?.label || value || 'Choose';
  return <div className="dd" ref={ref}>
    <button type="button" className="dd__btn" aria-label={ariaLabel ? `${ariaLabel}, ${currentLabel}` : undefined} aria-expanded={open} onClick={toggle}>
      <span className={triggerIcon ? 'dd__trigger-label' : undefined}>{triggerIcon || (label && <i className="dd__icon">{item?.icon || '·'}</i>)}{triggerText || currentLabel}</span>
      <span className="dd__caret" aria-hidden="true">⌄</span>
    </button>
    {open && <div className="dd__menu" role="listbox">
      {items.map((x) => <button type="button" role="option" aria-selected={x.value === value} key={x.value} className={'dd__item' + (x.value === value ? ' is-selected' : '')} onClick={() => { onChange(x.value); setOpen(false); }}>
        {!triggerIcon && <i className="dd__icon">{x.icon || '·'}</i>}{x.label}
      </button>)}
    </div>}
  </div>;
}

export const fmt = (d, options = {}) => {
  if (!d) return '—';
  const safeOptions = { ...options };
  delete safeOptions.second;
  return new Date(d).toLocaleString('en-US', {
    day: '2-digit', month: 'short', year: 'numeric',
    hour: '2-digit', minute: '2-digit',
    ...safeOptions, hour12: true, hourCycle: 'h12',
  });
};

export function AdminBar({ id, active, onNavigate }) {
  const { user, logout } = useAuth();
  const navigate = (event) => onNavigate?.(event);
  return (
    <div className="topbar">
      <div className="brand">assay<i>.</i></div>
      <Link className={'topbar__tab' + (active === 'forms' ? ' is-active' : '')} to="/admin/forms" onClick={navigate}>Forms</Link>
      <Link className={'topbar__tab' + (active === 'respondents' ? ' is-active' : '')} to="/admin/respondents" onClick={navigate}>Users</Link>
      <span className="spacer" />
      <span className="eyebrow">{user?.name} · Admin</span>
      <button className="link-btn" onClick={logout}>Sign out</button>
    </div>
  );
}

export function FormBar({ id, active, title, version, status, onNavigate, onTitleChange, onTitleBlur, actions }) {
  const navigate = (event) => onNavigate?.(event);
  return (
    <div className="form-context-bar">
      <div className="form-context-title">
        <span className="eyebrow">{version ? `v${version}` : 'Form'}{status ? ` · ${status.toLowerCase()}` : ''}</span>
        {onTitleChange
          ? <input className="form-context-title-input" aria-label="Form title" value={title || ''} onChange={(event) => onTitleChange(event.target.value)} onBlur={onTitleBlur} />
          : <b title={title}>{title || 'Form'}</b>}
      </div>
      <nav className="form-context-tabs" aria-label="Form sections">
        <Link className={active === 'builder' ? 'is-active' : ''} to={`/admin/forms/${id}/builder`} onClick={navigate}>Builder</Link>
        <Link className={active === 'audience' ? 'is-active' : ''} to={`/admin/forms/${id}/audience`} onClick={navigate}>Respondents</Link>
        <Link className={active === 'responses' ? 'is-active' : ''} to={`/admin/forms/${id}/responses`} onClick={navigate}>Responses</Link>
      </nav>
      {actions && <div className="form-context-actions">{actions}</div>}
    </div>
  );
}

export function PasswordEyeIcon({ visible }) {
  return <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.5" aria-hidden="true">
    <path d="M2 12s3.5-6 10-6 10 6 10 6-3.5 6-10 6S2 12 2 12Z" /><circle cx="12" cy="12" r="2.5" />
    {!visible && <path d="m3 3 18 18" />}
  </svg>;
}

export function PasswordField({ value, onChange, autoComplete, minLength, required }) {
  const [visible, setVisible] = useState(false);
  const label = visible ? 'Hide password' : 'Show password';
  return <div className="password-field">
    <input type={visible ? 'text' : 'password'} autoComplete={autoComplete} minLength={minLength} value={value} onChange={onChange} required={required} />
    <button type="button" className="respondent-password-icon password-field__toggle" aria-label={label} title={label} onClick={() => setVisible((current) => !current)}>
      <PasswordEyeIcon visible={visible} />
    </button>
  </div>;
}
