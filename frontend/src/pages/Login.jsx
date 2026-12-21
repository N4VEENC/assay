import { useState } from 'react';
import { Link, useNavigate, useSearchParams } from 'react-router-dom';
import { msg } from '../api';
import { home, useAuth } from '../auth.jsx';
import { PasswordField } from '../components.jsx';

export default function Login({ role }) {
  const isAdmin = role === 'ADMIN';
  const { login } = useAuth();
  const nav = useNavigate();
  const [query] = useSearchParams();
  const [form, setForm] = useState({ email: '', password: '' });
  const [error, setError] = useState('');
  const set = (key) => (event) => setForm({ ...form, [key]: event.target.value });

  const submit = async (event) => {
    event.preventDefault();
    setError('');
    try {
      const account = await login(form.email, form.password);
      if (account.mustChangePassword) {
        const returnTo = query.get('returnTo');
        nav('/respondent/first-password' + (returnTo ? '?returnTo=' + encodeURIComponent(returnTo) : ''), { replace: true });
        return;
      }
      if (account.role !== role) {
        nav(home(account), { replace: true });
        return;
      }
      const requested = query.get('returnTo');
      const isWrongPortal = requested?.startsWith('/admin/') && role !== 'ADMIN';
      nav(!isWrongPortal && requested ? requested : home(account), {
        replace: true,
        state: role === 'RESPONDENT' ? { loginSuccess: true } : undefined
      });
    } catch (cause) {
      setError(msg(cause));
    }
  };

  return (
    <div className={`auth-layout${isAdmin ? ' auth-layout--admin-login' : ''}`}>
      <div>
        <div className="brand">assay<i>.</i></div>
        <h1>{isAdmin ? <>Build and review<br />assessments.</> : <>Answer your<br />assessments.</>}</h1>
        <span className="eyebrow">{isAdmin ? 'Assay admin' : 'Assay user'}</span>
      </div>
      <div>
        {isAdmin ? <div className="login-heading"><span className="eyebrow">Admin sign in</span><Link className="link-btn" to="/respondent/login">User sign in</Link></div> : <span className="eyebrow">User sign in</span>}
        <form className="auth-box" onSubmit={submit}>
          <h2 className="h2">Welcome back</h2>
          <label className="field-label">Email</label>
          <input type="email" autoComplete="username" value={form.email} onChange={set('email')} required />
          <label className="field-label">Password</label>
          <PasswordField value={form.password} onChange={set('password')} autoComplete="current-password" required />
          <div className="error-text login-error">{error}</div>
          <button className="btn-solid login-submit">Sign in →</button>
          {!isAdmin && <p className="login-footer"><span className="muted">Your account must be created by an admin.</span></p>}
        </form>
      </div>
    </div>
  );
}
