import { Pause, Play, RefreshCw, RotateCcw, ShieldAlert, ShieldCheck, Trash2 } from 'lucide-react';
import React from 'react';
import type { OfflineDownloadItem, SecureStorageStatus } from '../../../electron/types';
import type { DesktopStrings } from '../i18n/strings';
import { formatBytes, formatExpiryDate } from './utils';

interface DownloadsViewProps {
  strings: DesktopStrings;
  isAuthenticated: boolean;
  secureStorage: SecureStorageStatus | null;
  items: OfflineDownloadItem[];
  totalStorageBytes: number;
  onPlayOffline: (item: OfflineDownloadItem) => void;
  onPause: (lessonId: number) => void;
  onResume: (lessonId: number) => void;
  onDelete: (lessonId: number) => void;
  onRecheckAll: () => void;
}

export const DownloadsView: React.FC<DownloadsViewProps> = ({
  strings,
  isAuthenticated,
  secureStorage,
  items,
  totalStorageBytes,
  onPlayOffline,
  onPause,
  onResume,
  onDelete,
  onRecheckAll
}) => {
  const grouped = new Map<string, OfflineDownloadItem[]>();
  for (const item of items) {
    const key = item.courseTitle || `Course #${item.courseId}`;
    const bucket = grouped.get(key) ?? [];
    bucket.push(item);
    grouped.set(key, bucket);
  }

  return (
    <div className="page-container">
      <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', flexWrap: 'wrap', gap: 12 }}>
        <div>
          <h1 style={{ margin: 0, fontSize: 24 }}>{strings.downloadsTitle}</h1>
          <div style={{ fontSize: 13.5, color: 'var(--text-muted)', marginTop: 4 }}>
            {strings.downloadsStorageUsed}: <strong>{formatBytes(totalStorageBytes)}</strong>
            {secureStorage?.available ? ` • Keyring: ${secureStorage.backend}` : ''}
          </div>
        </div>
        {isAuthenticated && items.length > 0 && (
          <button type="button" className="btn btn-outline" onClick={onRecheckAll}>
            <RefreshCw size={15} /> {strings.recheckOnline}
          </button>
        )}
      </div>

      {secureStorage && !secureStorage.available && (
        <div
          className="card"
          style={{
            borderColor: 'var(--warning)',
            background: 'var(--warning-soft)',
            display: 'flex',
            gap: 12,
            alignItems: 'flex-start'
          }}
        >
          <ShieldAlert size={20} color="var(--warning)" style={{ flexShrink: 0, marginTop: 2 }} />
          <div>
            <div style={{ fontWeight: 700, marginBottom: 4 }}>Persistent Offline Downloads Disabled</div>
            <div style={{ fontSize: 13.5 }}>{secureStorage.reason}</div>
          </div>
        </div>
      )}

      {!isAuthenticated ? (
        <div className="card">Sign in with your Google student account to view and manage encrypted offline downloads.</div>
      ) : items.length === 0 ? (
        <div className="card">{strings.downloadsEmpty}</div>
      ) : (
        Array.from(grouped.entries()).map(([courseTitle, list]) => (
          <div key={courseTitle} className="card" style={{ display: 'flex', flexDirection: 'column', gap: 12 }}>
            <div style={{ fontWeight: 800, fontSize: 16.5 }}>{courseTitle}</div>

            {list.map((item) => {
              const pct =
                item.preparingProgressPercent !== null
                  ? item.preparingProgressPercent
                  : item.totalBytes && item.totalBytes > 0
                    ? Math.min(100, Math.round((item.downloadedBytes / item.totalBytes) * 100))
                    : item.status === 'ready'
                      ? 100
                      : 0;

              return (
                <div
                  key={item.lessonId}
                  className="card-subtle"
                  style={{ display: 'flex', flexDirection: 'column', gap: 10 }}
                >
                  <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', gap: 10, flexWrap: 'wrap' }}>
                    <div>
                      <div style={{ fontWeight: 700, fontSize: 15 }}>{item.lessonTitle}</div>
                      <div style={{ fontSize: 12.5, color: 'var(--text-muted)', marginTop: 2 }}>
                        {item.preparingPhase
                          ? `${item.preparingPhase}${item.preparingProgressPercent !== null ? ` (${item.preparingProgressPercent}%)` : ''}`
                          : `${formatBytes(item.downloadedBytes)}${item.totalBytes ? ` / ${formatBytes(item.totalBytes)}` : ''}`}
                        {item.expiresAtEpochMs > 0 ? ` • Expires ${formatExpiryDate(item.expiresAtEpochMs)}` : ''}
                      </div>
                    </div>

                    <div style={{ display: 'flex', gap: 8, alignItems: 'center', flexWrap: 'wrap' }}>
                      <StatusBadge item={item} />

                      {item.status === 'ready' && !item.needsRedownload && !item.accessRevoked && (
                        <button type="button" className="btn btn-primary" onClick={() => onPlayOffline(item)}>
                          <Play size={14} /> Play Offline
                        </button>
                      )}

                      {(item.status === 'queued' || item.status === 'downloading') && (
                        <button type="button" className="btn btn-outline" onClick={() => onPause(item.lessonId)}>
                          <Pause size={14} /> {strings.pause}
                        </button>
                      )}

                      {item.status === 'paused' && (
                        <button type="button" className="btn btn-primary" onClick={() => onResume(item.lessonId)}>
                          <Play size={14} /> {strings.resume}
                        </button>
                      )}

                      {(item.status === 'failed' || item.status === 'expired') && !item.accessRevoked && (
                        <button type="button" className="btn btn-secondary" onClick={() => onResume(item.lessonId)}>
                          <RotateCcw size={14} /> {item.needsRedownload ? strings.redownload : strings.retry}
                        </button>
                      )}

                      <button type="button" className="btn btn-danger" onClick={() => onDelete(item.lessonId)}>
                        <Trash2 size={14} /> {strings.deleteOffline}
                      </button>
                    </div>
                  </div>

                  {(item.status === 'downloading' || item.status === 'verifying' || item.status === 'queued') && (
                    <div className="progress-track">
                      <div className="progress-fill" style={{ width: `${pct}%` }} />
                    </div>
                  )}

                  {item.errorMessage && (
                    <div style={{ fontSize: 13, color: item.accessRevoked ? 'var(--danger)' : 'var(--warning)' }}>
                      {item.errorMessage}
                    </div>
                  )}
                </div>
              );
            })}
          </div>
        ))
      )}
    </div>
  );
};

const StatusBadge: React.FC<{ item: OfflineDownloadItem }> = ({ item }) => {
  switch (item.status) {
    case 'ready':
      return (
        <span className="pill pill-success">
          <ShieldCheck size={13} /> Encrypted Ready
        </span>
      );
    case 'downloading':
      return <span className="pill pill-primary">Downloading</span>;
    case 'verifying':
      return <span className="pill pill-primary">Verifying</span>;
    case 'queued':
      return <span className="pill">Queued</span>;
    case 'paused':
      return <span className="pill">Paused</span>;
    case 'expired':
      return <span className="pill pill-warning">{item.needsRedownload ? 'Update Required' : 'Expired'}</span>;
    case 'failed':
      return <span className="pill pill-danger">{item.accessRevoked ? 'Revoked' : 'Failed'}</span>;
  }
};
