export function formatDurationMs(ms: number): string {
  const totalSec = Math.max(0, Math.floor(ms / 1000));
  const hrs = Math.floor(totalSec / 3600);
  const mins = Math.floor((totalSec % 3600) / 60);
  const secs = totalSec % 60;
  if (hrs > 0) {
    return `${hrs}:${String(mins).padStart(2, '0')}:${String(secs).padStart(2, '0')}`;
  }
  return `${String(mins).padStart(2, '0')}:${String(secs).padStart(2, '0')}`;
}

export function formatBytes(bytes: number | null | undefined): string {
  if (!bytes || bytes <= 0) return '0 B';
  if (bytes < 1024) return `${bytes} B`;
  const kb = bytes / 1024;
  if (kb < 1024) return `${kb.toFixed(1)} KB`;
  const mb = kb / 1024;
  if (mb < 1024) return `${mb.toFixed(1)} MB`;
  const gb = mb / 1024;
  return `${gb.toFixed(2)} GB`;
}

export function formatCoursePrice(pricePaisa: number | null): string {
  if (pricePaisa === null || pricePaisa === undefined) return 'Enrolled / Free';
  if (pricePaisa <= 0) return 'Free';
  const bdt = Math.round(pricePaisa / 100);
  return `৳${bdt.toLocaleString()}`;
}

export function formatExpiryDate(epochMs: number): string {
  if (!epochMs || epochMs <= 0) return 'Unknown expiry';
  try {
    return new Date(epochMs).toLocaleString(undefined, {
      month: 'short',
      day: 'numeric',
      hour: '2-digit',
      minute: '2-digit'
    });
  } catch {
    return String(epochMs);
  }
}

export function isEnrollmentExpired(expiresAt: string | null | undefined, explicitExpired?: boolean): boolean {
  if (explicitExpired) return true;
  if (!expiresAt || !expiresAt.trim()) return false;
  const ms = Date.parse(expiresAt);
  return Number.isFinite(ms) && ms <= Date.now();
}
