import { DD } from '../components.jsx';

export const defaultPasswordExpiryParts = () => {
  const date = new Date();
  date.setDate(date.getDate() + 7);
  const pad = (n) => String(n).padStart(2, '0');
  return {
    date: `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())}`,
    hour: '09',
    minute: '00',
    period: 'AM',
  };
};

export const passwordExpiryToIso = (parts) => {
  if (!parts?.date) return null;
  const match = parts.date.match(/^(\d{4})-(\d{2})-(\d{2})$/);
  if (!match) return null;
  let hour = Number(parts.hour);
  const minute = Number(parts.minute);
  if (!Number.isInteger(hour) || hour < 1 || hour > 12 || !Number.isInteger(minute) || minute < 0 || minute > 59) return null;
  if (parts.period === 'PM' && hour !== 12) hour += 12;
  if (parts.period === 'AM' && hour === 12) hour = 0;
  const date = new Date(Number(match[1]), Number(match[2]) - 1, Number(match[3]), hour, minute);
  return Number.isNaN(date.getTime()) ? null : date.toISOString();
};

const hourItems = Array.from({ length: 12 }, (_, i) => {
  const value = String(i + 1).padStart(2, '0');
  return { value, label: value };
});
const minuteItems = Array.from({ length: 60 }, (_, i) => {
  const value = String(i).padStart(2, '0');
  return { value, label: value };
});
const periodItems = [{ value: 'AM', label: 'AM' }, { value: 'PM', label: 'PM' }];

export default function PasswordExpiryField({ value, onChange, label }) {
  const update = (patch) => onChange({ ...value, ...patch });
  return (
    <div className="password-expiry-field">
      <span className="field-label">{label}</span>
      <div className="password-expiry-row">
        <input type="date" value={value.date} onChange={(event) => update({ date: event.target.value })} />
        <div className="password-expiry-time">
          <DD value={value.hour} items={hourItems} ariaLabel="Expiry hour" onChange={(hour) => update({ hour })} />
          <DD value={value.minute} items={minuteItems} ariaLabel="Expiry minute" onChange={(minute) => update({ minute })} />
          <DD value={value.period} items={periodItems} ariaLabel="Expiry period" onChange={(period) => update({ period })} />
        </div>
      </div>
      <small className="muted">Default: 7 days. The password expires at this local date and time.</small>
    </div>
  );
}
