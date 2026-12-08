import { useEffect, useState } from 'react';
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
  useEffect(() => {
    const close = (e) => { if (!e.target.closest('.dd')) setOpen(false); };
    document.addEventListener('click', close);
    const key = (e) => { if (e.key === 'Escape') setOpen(false); };
    document.addEventListener('keydown', key);
    return () => { document.removeEventListener('click', close); document.removeEventListener('keydown', key); };
  }, []);
  const item = items.find((x) => x.value === value);
  const currentLabel = item?.label || value || 'Choose';
  return <div className="dd"><button type="button" className="dd__btn" aria-label={ariaLabel ? `${ariaLabel}, ${currentLabel}` : undefined} aria-expanded={open} onClick={() => setOpen(!open)}><span className={triggerIcon ? 'dd__trigger-label' : undefined}>{triggerIcon || (label && <i className="dd__icon">{item?.icon || '·'}</i>)}{triggerText || currentLabel}</span><span className="dd__caret" aria-hidden="true">⌄</span></button>{open && <div className="dd__menu" role="listbox">{items.map((x) => <button type="button" role="option" aria-selected={x.value === value} key={x.value} className={'dd__item' + (x.value === value ? ' is-selected' : '')} onClick={() => { onChange(x.value); setOpen(false); }}>{!triggerIcon && <i className="dd__icon">{x.icon || '·'}</i>}{x.label}</button>)}</div>}</div>;
}

export const fmt = (d, options) => (d ? new Date(d).toLocaleString('en-GB', { day: '2-digit', month: 'short', year: 'numeric', hour: '2-digit', minute: '2-digit', ...options }) : '—');

export function AdminBar({ id, active, onNavigate }) {
  const { user, logout } = useAuth();
  const navigate = (event) => onNavigate?.(event);
  return (
    <div className="topbar">
      <div className="brand">assay<i>.</i></div>
      <Link className={'topbar__tab' + (active === 'forms' ? ' is-active' : '')} to="/admin/forms" onClick={navigate}>Forms</Link>
      <Link className={'topbar__tab' + (active === 'respondents' ? ' is-active' : '')} to="/admin/respondents" onClick={navigate}>Respondents</Link>
      {id && <Link className={'topbar__tab' + (active === 'builder' ? ' is-active' : '')} to={`/admin/forms/${id}/builder`} onClick={navigate}>Builder</Link>}
      {id && <Link className={'topbar__tab' + (active === 'audience' ? ' is-active' : '')} to={`/admin/forms/${id}/audience`} onClick={navigate}>Audience</Link>}
      {id && <Link className={'topbar__tab' + (active === 'responses' ? ' is-active' : '')} to={`/admin/forms/${id}/responses`} onClick={navigate}>Responses</Link>}
      <span className="spacer" />
      <span className="eyebrow">{user?.name} · Admin</span>
      <button className="link-btn" onClick={logout}>Sign out</button>
    </div>
  );
}
