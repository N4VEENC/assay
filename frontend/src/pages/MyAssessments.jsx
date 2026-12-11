import TableScroll from '../components/TableScroll.jsx';
import { useEffect, useState } from 'react';
import { useLocation, useNavigate } from 'react-router-dom';
import { api, msg } from '../api';
import { useAuth } from '../auth.jsx';
import { fmt } from '../components.jsx';

function statusText(row) {
  if (row.submissionStatus === 'SUBMITTED') return `Submitted ${fmt(row.submittedAt)}`;
  if (row.submissionStatus === 'DRAFT') return `In progress · saved ${fmt(row.lastSavedAt)}`;
  if (!row.linkActive) return 'Unavailable';
  if (row.displayStatus === 'PUBLISHED') return `Opens ${fmt(row.opensAt)}`;
  if (row.displayStatus === 'EXPIRED') return 'Expired';
  if (row.displayStatus === 'CLOSED') return 'Closed';
  return 'Open';
}

function dotClass(row) {
  if (row.submissionStatus === 'SUBMITTED') return 'status-dot--ok';
  if (!row.linkActive || row.displayStatus === 'CLOSED' || row.displayStatus === 'EXPIRED') return 'status-dot--bad';
  if (row.submissionStatus === 'DRAFT') return 'status-dot--info';
  return row.displayStatus === 'OPEN' ? 'status-dot--ok' : '';
}

function actionLabel(row) {
  if (row.submissionStatus === 'SUBMITTED') return row.readOnly ? 'View response' : 'Edit response';
  if (row.submissionStatus === 'DRAFT') return row.readOnly ? 'View response' : 'Continue';
  if (!row.linkActive) return 'Unavailable';
  if (row.displayStatus === 'PUBLISHED') return `Opens ${fmt(row.opensAt)}`;
  if (row.displayStatus === 'EXPIRED') return 'Expired';
  if (row.displayStatus === 'CLOSED') return 'Closed';
  return 'Start';
}

export default function MyAssessments() {
  const { user, logout } = useAuth();
  const nav = useNavigate();
  const location = useLocation();
  const [rows, setRows] = useState(null);
  const [error, setError] = useState('');

  const load = async () => {
    setError('');
    try {
      const { data } = await api.get('/respondent/assessments');
      setRows(data);
    } catch (e) {
      setError(msg(e));
      setRows([]);
    }
  };

  useEffect(() => { load(); }, []);

  const open = async (row) => {
    if (row.submissionId && row.submissionStatus === 'SUBMITTED' && row.formUpdated) {
      try {
        const { data } = await api.post(`/respondent/assessments/${row.formId}/start`);
        nav(`/fill/${data.submissionId}`);
        return;
      } catch (e) {
        setError(msg(e));
        await load();
        return;
      }
    }
    if (row.submissionId) {
      nav(`/fill/${row.submissionId}`);
      return;
    }
    try {
      const { data } = await api.post(`/respondent/assessments/${row.formId}/start`);
      nav(`/fill/${data.submissionId}`);
    } catch (e) {
      setError(msg(e));
      await load();
    }
  };

  const ordered = rows ? [...rows].sort((a, b) => {
    const aDone = a.submissionStatus === 'SUBMITTED' ? 1 : 0;
    const bDone = b.submissionStatus === 'SUBMITTED' ? 1 : 0;
    return aDone - bDone || a.title.localeCompare(b.title);
  }) : [];

  return (
    <>
      <div className="topbar">
        <div className="brand">assay<i>.</i></div>
        <span className="topbar__tab is-active">My assessments</span>
        <span className="spacer" />
        <span className="eyebrow">{user?.name}</span>
        <button className="link-btn" onClick={logout}>Sign out</button>
      </div>
      <main className="page assessments-page">
        <div className="assessments-heading">
          <h1 className="h2">My assessments</h1>
        </div>
        <p className="assessment-session" role="status">
          <span className="status-dot status-dot--ok" aria-hidden="true" />
          {location.state?.passwordChanged ? 'Password updated · signed in' : location.state?.loginSuccess ? `Sign-in complete · ${user?.name || 'respondent'}` : `Signed in as ${user?.name || user?.email || 'respondent'}`}
        </p>
        {rows === null ? <p className="muted">Loading</p> : error ? (
          <div className="assessments-empty">
            <p className="error-text">{error}</p>
            <button className="link-btn" onClick={load}>Try again</button>
          </div>
        ) : rows.length === 0 ? (
          <p className="assessments-empty muted">No assessments assigned or started.</p>
        ) : (
          <TableScroll label="My assessments table" pinFirst>
            <table className="table assessments-table">
              <thead><tr><th>Assessment</th><th>Due</th><th>Progress</th><th>Status</th><th>Action</th></tr></thead>
              <tbody>{ordered.map((row) => {
                const label = actionLabel(row);
                const disabled = ['Unavailable', 'Expired', 'Closed'].includes(label) || label.startsWith('Opens ');
                const progress = row.submissionStatus === 'SUBMITTED'
                  ? 'Complete'
                  : row.submissionStatus === 'DRAFT'
                    ? `${row.answeredCount} of ${row.totalCount} answered`
                    : 'Not started';
                return (
                  <tr key={row.formId}>
                    <td><span className="table-identity" title={row.title}>{row.title}</span></td>
                    <td className="mono">{fmt(row.expiresAt)}</td>
                    <td className="assessment-progress">{progress}</td>
                    <td><span className={'status-dot ' + dotClass(row)} />{statusText(row)}</td>
                    <td>{disabled
                      ? <span className="muted">{label}</span>
                      : <button className="link-btn assessment-action" onClick={() => open(row)}>{label} →</button>}
                    </td>
                  </tr>
                );
              })}</tbody>
            </table>
          </TableScroll>
        )}
      </main>
    </>
  );
}
