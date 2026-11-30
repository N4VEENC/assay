import { createContext, useContext, useEffect, useState } from 'react';
import { Navigate, useLocation } from 'react-router-dom';
import { api, refresh, setToken } from './api';

const Ctx = createContext(null);
export const useAuth = () => useContext(Ctx);

export function AuthProvider({ children }) {
  const [user, setUser] = useState(null);
  const [loading, setLoading] = useState(true);
  const [passwordChangeActive, setPasswordChangeActive] = useState(false);
  useEffect(() => { refresh().then((d) => { setUser(d.user); setPasswordChangeActive(false); }).catch(() => {}).finally(() => setLoading(false)); }, []);
  const accept = (d) => { setToken(d.accessToken); setUser(d.user); return d.user; };
  const login = async (email, password) => {
    const { data } = await api.post('/auth/login', { email, password });
    if (data.mustChangePassword) {
      setToken(data.passwordChangeToken);
      setUser(null);
      setPasswordChangeActive(true);
      return { mustChangePassword: true };
    }
    return accept(data);
  };
  const changeTemporaryPassword = async (password) => {
    const user = accept((await api.post('/auth/password/first-change', { password })).data);
    setPasswordChangeActive(false);
    return user;
  };
  const logout = async () => {
    const destination = user?.role === 'ADMIN' ? '/admin/login' : '/respondent/login';
    try { await api.post('/auth/logout'); } catch { /* ignore */ }
    setToken(null); setUser(null); setPasswordChangeActive(false); window.location.href = destination;
  };
  return <Ctx.Provider value={{ user, loading, passwordChangeActive, login, changeTemporaryPassword, logout }}>{children}</Ctx.Provider>;
}

export const home = (u) => (u?.role === 'ADMIN' ? '/admin/forms' : '/');

export function Guard({ role, children }) {
  const { user, loading } = useAuth();
  const loc = useLocation();
  if (loading) return <div className="page muted">Loading</div>;
  if (!user) return <Navigate to={(role === 'ADMIN' ? '/admin/login' : '/respondent/login') + '?returnTo=' + encodeURIComponent(loc.pathname)} replace />;
  if (role && user.role !== role) return <Navigate to={home(user)} replace />;
  return children;
}
