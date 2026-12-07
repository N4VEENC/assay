import { useEffect, useId, useRef, useState } from 'react';
import { createPortal } from 'react-dom';
import { getLayoutScale } from '../components.jsx';

export function RecordActions({ label, actions }) {
  const id = useId();
  const menu = useRef(null);
  const trigger = useRef(null);
  const [expanded, setExpanded] = useState(false);

  useEffect(() => {
    const popup = menu.current;
    const close = () => popup.hidePopover();
    const stopWatchingPosition = () => {
      window.removeEventListener('resize', close);
      document.removeEventListener('scroll', close, true);
    };
    const update = () => {
      const open = popup.matches(':popover-open');
      setExpanded(open);
      if (open) {
        window.addEventListener('resize', close);
        document.addEventListener('scroll', close, true);
      } else stopWatchingPosition();
    };
    popup.addEventListener('toggle', update);
    return () => {
      popup.removeEventListener('toggle', update);
      stopWatchingPosition();
    };
  }, []);

  const open = (event) => {
    event.preventDefault();
    const popup = menu.current;
    if (popup.matches(':popover-open')) return popup.hidePopover();
    const anchor = trigger.current.getBoundingClientRect();
    popup.showPopover({ source: trigger.current });
    const { width, height } = popup.getBoundingClientRect();
    const scale = getLayoutScale();
    const top = anchor.bottom + height <= window.innerHeight ? anchor.bottom : Math.max(0, anchor.top - height);
    popup.style.top = `${top / scale}px`;
    popup.style.left = `${Math.max(0, anchor.right - width) / scale}px`;
    popup.querySelector('button').focus({ preventScroll: true });
  };

  return <>
    <button ref={trigger} type="button" className="link-btn" popovertarget={id} aria-label={`Actions for ${label}`} aria-expanded={expanded} aria-controls={id} onClick={open}>
      Actions <span className="dd__caret" aria-hidden="true">▾</span>
    </button>
    {createPortal(<div ref={menu} id={id} popover="auto" className="dd dd__menu table-actions-menu" role="group" aria-label={`Actions for ${label}`}>
      {actions.map(action => <button key={action.label} className={`dd__item${action.danger ? ' link-btn--danger' : ''}`} onClick={() => {
        menu.current.hidePopover();
        trigger.current.focus({ preventScroll: true });
        action.run();
      }}>{action.label}</button>)}
    </div>, document.body)}
  </>;
}

export function RecordDialog({ title, children, confirmLabel, danger, pending, error, onConfirm, onClose }) {
  const headingId = useId();
  const dialog = useRef(null);
  useEffect(() => {
    const element = dialog.current;
    element.showModal();
    return () => element.close();
  }, []);
  return <dialog ref={dialog} className="admin-record-dialog" aria-labelledby={headingId} onCancel={event => {
    event.preventDefault();
    if (!pending) onClose();
  }}>
    <h2 id={headingId} className="h3">{title}</h2>
    {children}
    {error && <p className="error-text" role="alert">{error}</p>}
    <div className="row">
      <button className="link-btn" disabled={pending} onClick={onClose}>{confirmLabel ? 'Cancel' : 'Close'}</button>
      {confirmLabel && <button className={danger ? 'link-btn link-btn--danger' : 'btn-solid'} disabled={pending} onClick={onConfirm}>{pending ? 'Working…' : confirmLabel}</button>}
    </div>
  </dialog>;
}
