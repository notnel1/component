const dateFormat = new Intl.DateTimeFormat(undefined, { year: "numeric", month: "short", day: "numeric" });
const dateTimeFormat = new Intl.DateTimeFormat(undefined, {
  year: "numeric", month: "short", day: "numeric", hour: "numeric", minute: "2-digit",
});
const numberFormat = new Intl.NumberFormat();

export function formatDate(value?: string | null): string {
  return value ? dateFormat.format(new Date(value)) : "—";
}

export function formatDateTime(value?: string | null): string {
  return value ? dateTimeFormat.format(new Date(value)) : "—";
}

export function formatNumber(value?: number | null): string {
  return value === undefined || value === null ? "—" : numberFormat.format(value);
}

export function formatDuration(seconds?: number | null): string {
  if (seconds === undefined || seconds === null) return "—";
  if (seconds < 60) return `${seconds}s`;
  const minutes = Math.floor(seconds / 60);
  return `${minutes}m ${seconds % 60}s`;
}

export function timeAgo(value?: string | null): string {
  if (!value) return "never";
  const seconds = Math.round((Date.now() - new Date(value).getTime()) / 1000);
  if (seconds < 60) return "just now";
  const minutes = Math.round(seconds / 60);
  if (minutes < 60) return `${minutes} min ago`;
  const hours = Math.round(minutes / 60);
  if (hours < 24) return `${hours} h ago`;
  return formatDateTime(value);
}
