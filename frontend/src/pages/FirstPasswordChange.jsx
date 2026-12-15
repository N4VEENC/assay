import { useEffect, useState } from 'react';
import { useNavigate, useSearchParams } from 'react-router-dom';
import { msg } from '../api';
import { useAuth } from '../auth.jsx';
import { PasswordField } from '../components.jsx';

export default function FirstPasswordChange() {
  const { changeTemporaryPassword, passwordChangeActive } = useAuth();
  const nav = useNavigate();
  const [query] = useSearchParams();
  const [password, setPassword] = useState('');
  const [confirm, setConfirm] = useState('');
  const [error, setError] = useState('');

  useEffect(() => { if (!passwordChangeActive) nav('/respondent/login', { replace: true }); }, [passwordChangeActive, nav]);

  const submit = async (event) => {
    event.preventDefault();
    setError('');
    if (password.length < 8) { setError('Use at least 8 characters.'); return; }
    if (password !== confirm) { setError('Passwords do not match.'); return; }
    try {
      await changeTemporaryPassword(password);
      nav(query.get('returnTo') || '/', { replace: true, state: { loginSuccess: true, passwordChanged: true } });
    } catch (cause) {
      setError(msg(cause));
    }
  };

  return (
    <div className="auth-layout">
      <div>
        <div className="brand">assay<i>.</i></div>
        <h1>Set your<br />password.</h1>
        <span className="eyebrow">User account</span>
      </div>
      <div>
        <span className="eyebrow">First sign in</span>
        <form className="auth-box" onSubmit={submit}>
          <h2 className="h2">Choose a password</h2>
          <label className="field-label">New password</label>
          <PasswordField value={password} onChange={(e) => setPassword(e.target.value)} autoComplete="new-password" minLength={8} required />
          <label className="field-label">Confirm password</label>
          <PasswordField value={confirm} onChange={(e) => setConfirm(e.target.value)} autoComplete="new-password" minLength={8} required />
          <div className="error-text login-error">{error}</div>
          <button className="btn-solid login-submit">Save password →</button>
        </form>
      </div>
    </div>
  );
}
