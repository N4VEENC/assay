export function countPct(count, total) {
  if (!total) return '—';
  const pct = total > 0 ? Math.round((count * 100) / total) : 0;
  return `${count} of ${total} (${pct}%)`;
}

export function fmt1(value) {
  return value == null || !Number.isFinite(Number(value)) ? '—' : Number(value).toFixed(1);
}

export function onePersonPct(total) {
  if (!total) return '—';
  return `${Number((100 / total).toFixed(1))}%`;
}

export function countLine(counts) {
  return (counts || []).filter((row) => row.value != null).map((row) => `${row.value}:${row.count}`).join(' · ') || '—';
}

export function percent(value) {
  return value == null || !Number.isFinite(Number(value)) ? '—' : `${Math.round(Number(value))}%`;
}
