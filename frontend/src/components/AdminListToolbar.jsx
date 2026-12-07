import { DD } from '../components.jsx';

const paths = {
  status: 'M4 6h16m-13 6h10m-7 6h4',
  audience: 'M16 21v-2a4 4 0 0 0-4-4H7a4 4 0 0 0-4 4v2m18 0v-2a4 4 0 0 0-3-3.9M13 6a3.5 3.5 0 0 1 0 5m3-5a3.5 3.5 0 0 1 0 5M9.5 5a3.5 3.5 0 1 0 0 7 3.5 3.5 0 0 0 0-7',
  sort: 'M7 4v16m-3-3 3 3 3-3m7 3V4m-3 3 3-3 3 3',
  search: 'm20 20-4.5-4.5M17 11a6 6 0 1 1-12 0 6 6 0 0 1 12 0Z',
};

function ToolbarIcon({ type }) {
  return <svg className="admin-list-icon" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.5" aria-hidden="true"><path d={paths[type]} /></svg>;
}

export function AdminListFilter({ type, label, defaultValue, value, items, onChange }) {
  const applied = value !== defaultValue;
  return <div className={`admin-list-filter${applied ? ' is-applied' : ''}`}>
    <DD value={value} items={items} onChange={onChange} ariaLabel={label}
      triggerIcon={<ToolbarIcon type={type} />} triggerText={applied ? undefined : label} />
  </div>;
}

export default function AdminListToolbar({ title, action, otherView, alternate, onViewChange, viewDisabled, searchLabel, query, onSearch, children }) {
  return <>
    <div className="toolbar admin-list-heading">
      <h1 className="h2">{title}</h1>
      {action}
    </div>
    <div className="toolbar admin-list-toolbar">
      <div className="admin-list-controls">
        <div className="admin-list-views" role="group" aria-label={`${title} views`}>
          <button type="button" aria-pressed={!alternate} disabled={viewDisabled} onClick={() => onViewChange(false)}>Active</button>
          <button type="button" aria-pressed={alternate} disabled={viewDisabled} onClick={() => onViewChange(true)}>{otherView}</button>
        </div>
        <div className="admin-list-filters" role="group" aria-label={`${title} filters and sorting`}>{children}</div>
      </div>
      <label className="admin-list-search">
        <ToolbarIcon type="search" />
        <input type="search" aria-label={searchLabel} placeholder={searchLabel} value={query} onChange={event => onSearch(event.target.value)} />
      </label>
    </div>
  </>;
}
